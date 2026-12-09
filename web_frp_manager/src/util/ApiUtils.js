/* ==================== 前端请求统一出口 ====================
 * 规范：所有接口方法写在本文件，页面/组件/store 一律不直接调 axios。
 * 按后端模块分组：AuthApi（登录鉴权）、DashboardApi（概览）。
 * 后端统一响应体：{ code: 200, msg, data }，非 200 视为失败。
 */
import axios from "axios";
import { clearToken, getToken } from "./token";
import { emitUnauthorized, notifyError, notifySuccess } from "./notify";

/** 后端返回非成功码或网络异常时抛出的错误对象 */
export class ApiError extends Error {
  constructor(message, code = -1, payload = null) {
    super(message);
    this.name = "ApiError";
    this.code = code;
    this.payload = payload;
  }
}

const http = axios.create({
  baseURL: "/api",
  timeout: 15000,
  headers: { "Content-Type": "application/json" },
});

// 请求拦截：自动带上 Bearer token
http.interceptors.request.use((config) => {
  const token = getToken();
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

// 响应拦截：仅对「需要登录的业务接口」做 401 统一处理；
// 登录/初始化/状态探测本身返回 401 时要保留后端原文（如「用户名或密码错误」）
const AUTH_ENDPOINTS = ["/auth/login", "/auth/setup", "/auth/status"];

http.interceptors.response.use(
  (response) => response,
  (error) => {
    const status = error?.response?.status;
    const url = error?.config?.url || "";
    const isAuthEndpoint = AUTH_ENDPOINTS.some((path) => url.includes(path));
    if (status === 401 && !isAuthEndpoint) {
      clearToken();
      emitUnauthorized();
      const message = error?.response?.data?.msg || "登录状态已失效，请重新登录";
      return Promise.reject(new ApiError(message, 401));
    }
    return Promise.reject(error);
  }
);

/**
 * 统一处理请求结果：解包 { code, msg, data }、归一化错误、按需提示。
 * @param {Promise} promise axios 请求
 * @param {{ onSuccess?: Function, onError?: Function, successMsg?: string, silent?: boolean }} options
 * @returns {Promise<any>} 解包后的 data
 */
export function handleResponse(promise, options = {}) {
  const { onSuccess, onError, successMsg = "", silent = false } = options;
  return promise
    .then((response) => {
      const body = response?.data;
      if (!body || typeof body !== "object" || body.code === undefined) {
        throw new ApiError("响应格式异常，请稍后重试", -1);
      }
      if (body.code !== 200) {
        throw new ApiError(body.msg || "请求失败", body.code, body.data);
      }
      if (successMsg) {
        notifySuccess(successMsg);
      }
      if (typeof onSuccess === "function") {
        onSuccess(body.data);
      }
      return body.data;
    })
    .catch((error) => {
      const apiError = normalizeError(error);
      if (typeof onError === "function") {
        onError(apiError);
      } else if (!silent && apiError.code !== 401) {
        notifyError(apiError.message);
      }
      throw apiError;
    });
}

/** 把 axios 网络错误/超时错误归一化成 ApiError（带可读中文提示） */
function normalizeError(error) {
  if (error instanceof ApiError) {
    return error;
  }
  const status = error?.response?.status;
  if (error?.code === "ECONNABORTED") {
    return new ApiError("请求超时，请稍后重试", 408);
  }
  if (!error?.response) {
    return new ApiError("无法连接服务，请稍后重试", 0);
  }
  return new ApiError(error.response?.data?.msg || `请求失败（HTTP ${status}）`, status ?? -1);
}

/* ==================== 鉴权模块 ==================== */
export const AuthApi = {
  /** GET /api/auth/status —— 是否已完成首次初始化（免登录） */
  status: (options) => handleResponse(http.get("/auth/status"), options),

  /** POST /api/auth/setup —— 首次初始化管理员账号，成功后直接返回登录 token */
  setup: ({ username, password, displayName }, options) =>
    handleResponse(http.post("/auth/setup", { username, password, displayName }), options),

  /** POST /api/auth/login —— 账号密码登录，返回 token 与用户信息 */
  login: ({ username, password }, options) =>
    handleResponse(http.post("/auth/login", { username, password }), options),

  /** POST /api/auth/logout —— 注销当前会话 */
  logout: (options) => handleResponse(http.post("/auth/logout"), options),

  /** GET /api/auth/me —— 当前登录用户信息 */
  me: (options) => handleResponse(http.get("/auth/me"), options),

  /** PUT /api/auth/profile —— 修改用户名 / 昵称 */
  updateProfile: ({ username, displayName }, options) =>
    handleResponse(http.put("/auth/profile", { username, displayName }), options),

  /** PUT /api/auth/password —— 修改密码（需当前密码，成功后其它设备下线） */
  changePassword: ({ currentPassword, newPassword }, options) =>
    handleResponse(
      http.put("/auth/password", { currentPassword, newPassword }, { timeout: 20000 }),
      options
    ),
};

/* ==================== 概览模块 ==================== */
export const DashboardApi = {
  /** GET /api/dashboard/overview —— FRP 环境、配置摘要与统计 */
  overview: (options) => handleResponse(http.get("/dashboard/overview"), options),
};

/* ==================== 本机文件能力 ==================== */
export const FsApi = {
  /**
   * POST /api/fs/pick —— 在「后端所在机器」弹出系统文件选择框，返回绝对路径。
   * 不传 path，由后端弹窗；kind=exe|config|any 决定文件过滤。
   */
  pick: ({ kind = "any", initialDir = "" } = {}, options) =>
    handleResponse(http.post("/fs/pick", { kind, initialDir }, { timeout: 300000 }), options),
};

/* ==================== 配置档案模块 ==================== */
export const ProfileApi = {
  /** GET /api/profiles —— 档案列表，可按角色过滤 */
  list: ({ role } = {}, options) =>
    handleResponse(http.get("/profiles", { params: role ? { role } : {} }), options),

  /** GET /api/profiles/template —— 网页托管配置的 JSON 模板 */
  template: (role, options) =>
    handleResponse(http.get("/profiles/template", { params: { role } }), options),

  /** POST /api/profiles/config/validate —— 校验表单配置，返回错误与将写入的 JSON 预览 */
  validateConfig: (payload, options) =>
    handleResponse(http.post("/profiles/config/validate", payload), options),

  /** GET /api/profiles/{id}/preview —— 预览档案当前生效的配置内容 */
  preview: (id, options) => handleResponse(http.get(`/profiles/${id}/preview`), options),

  /** POST /api/profiles/config/inspect —— 校验一份本地配置文件（只读，不落库） */
  inspectConfig: (payload, options) =>
    handleResponse(http.post("/profiles/config/inspect", payload), options),

  /**
   * POST /api/profiles/config/parse —— 把本地配置文件（toml/json）解析成 JSON 结构。
   * 用于「用表单编辑」：把外部配置接管到表单，此时不写原文件；
   * 保存时若带 writeBack=true + configPath，后端会按原格式写回该文件（覆盖前自动备份）。
   * 返回 { config, configPath, format, writeBackSupported }
   */
  parseExternalConfig: (payload, options) =>
    handleResponse(http.post("/profiles/config/parse", payload), options),

  /** POST /api/profiles —— 新增档案 */
  create: (payload, options) => handleResponse(http.post("/profiles", payload), options),

  /** PUT /api/profiles/{id} —— 编辑档案（角色不可改） */
  update: (id, payload, options) => handleResponse(http.put(`/profiles/${id}`, payload), options),

  /**
   * PUT /api/profiles/{id}/auto-start —— 只切换「自启」开关（不动配置内容）。
   * 开启后：管理台启动时自动运行，并由后台心跳每 5 分钟检查一次是否还在运行。
   */
  setAutoStart: (id, enabled, options) =>
    handleResponse(http.put(`/profiles/${id}/auto-start`, { enabled }), options),

  /** DELETE /api/profiles/{id} —— 删除档案 */
  remove: (id, options) => handleResponse(http.delete(`/profiles/${id}`), options),

};

/* ==================== 配置库模块（表单生成的 JSON 配置） ==================== */
export const ConfigLibraryApi = {
  /** GET /api/config-library?role= —— 列出配置库条目 */
  list: (role, options) =>
    handleResponse(http.get("/config-library", { params: role ? { role } : {} }), options),

  /** GET /api/config-library/{fileName} —— 读取条目内容 */
  read: (fileName, options) =>
    handleResponse(http.get(`/config-library/${encodeURIComponent(fileName)}`), options),

  /** POST /api/config-library —— 保存条目（后端会先做语义校验） */
  save: (payload, options) => handleResponse(http.post("/config-library", payload), options),

  /** DELETE /api/config-library/{fileName} —— 删除条目 */
  remove: (fileName, options) =>
    handleResponse(http.delete(`/config-library/${encodeURIComponent(fileName)}`), options),
};

/* ==================== 系统设置模块（程序路径等全局配置） ==================== */
export const SettingsApi = {
  /** GET /api/settings —— 读取设置（程序路径、数据根目录、存储目录） */
  get: (options) => handleResponse(http.get("/settings"), options),

  /** PUT /api/settings —— 保存程序路径 */
  update: (payload, options) => handleResponse(http.put("/settings", payload), options),

  /**
   * POST /api/settings/root/preview —— 预览切换数据根目录会搬哪些文件（不动磁盘）。
   * 返回 { rootDir, currentRoot, exists, writable, switchable, hasDatabase, items[], warnings[] }
   */
  previewRoot: (rootDir, options) =>
    handleResponse(http.post("/settings/root/preview", { rootDir }), options),

  /**
   * POST /api/settings/root/apply —— 执行切换：复制数据 + 写引导文件。
   * 结果 restartRequired=true 时必须提示「重启服务后生效」（数据库路径启动时已绑定）。
   */
  applyRoot: (rootDir, options) =>
    handleResponse(http.post("/settings/root/apply", { rootDir }, { timeout: 120000 }), options),

  /** POST /api/settings/root/confirm —— 就用默认目录（不切换、不重启） */
  confirmRoot: (options) => handleResponse(http.post("/settings/root/confirm"), options),
};

/* ==================== 文件上传（程序 / 配置文件） ====================
 * 为什么不用「让用户填路径」：服务可能在 Linux 服务器上、或无桌面会话，
 * 弹不出文件对话框；浏览器唯一能把本机文件交给服务端的通道就是 multipart 上传。
 */

/**
 * 统一的 multipart 提交：带进度回调，超时放宽到 5 分钟（大文件 + 慢链路）。
 * @param {string} url 相对 /api 的路径
 * @param {File} file 浏览器选中的文件
 * @param {{ onProgress?: (percent: number) => void }} extras
 */
function postFile(url, file, { onProgress, ...options } = {}) {
  const form = new FormData();
  form.append("file", file, file?.name || "upload");
  return handleResponse(
    http.post(url, form, {
      timeout: 300000,
      onUploadProgress: (event) => {
        if (typeof onProgress === "function" && event?.total) {
          onProgress(Math.round((event.loaded / event.total) * 100));
        }
      },
    }),
    options
  );
}

export const UploadApi = {
  /**
   * POST /api/upload/exe/{role} —— 上传 frps/frpc 可执行程序。
   * 成功后后端自动把该文件登记为当前程序路径，返回 { path, formatLabel, platformMatch, warning }。
   */
  exe: ({ role, file } = {}, options) => postFile(`/upload/exe/${role}`, file, options),

  /**
   * POST /api/upload/config/{role} —— 上传配置文件，返回 { path, formatLabel, warning }。
   * 前端把 path 回填到档案表单，保存时仍走原有校验。
   */
  config: ({ role, file } = {}, options) => postFile(`/upload/config/${role}`, file, options),
};

/* ==================== 代理总览（只读聚合） ==================== */
export const ProxyApi = {
  /**
   * GET /api/proxies/overview —— 所有 frpc 配置里的 proxies，按配置分组。
   * 返回 { groups: [{ profileId, profileName, active, running, pid, configPath, proxies[] }], stats }
   */
  overview: (options) => handleResponse(http.get("/proxies/overview"), options),
};

/* ==================== 运行监控（frps 内置面板，只读） ==================== */

/**
 * 监控目标参数：remoteId 优先（远程端），否则 profileId（本机运行实例）。
 * 两者只能传一个，后端按这个顺序选目标。
 */
function monitorTargetParams({ profileId, remoteId } = {}) {
  if (remoteId) {
    return { remoteId };
  }
  return profileId ? { profileId } : {};
}

export const MonitorApi = {
  /**
   * GET /api/monitor/overview —— 面板概况 + 代理运行状态 + 统计。
   * profileId = 本机运行中的 frps 实例；remoteId = 已配置的远程端（服务器/docker 里的 frps）；
   * 不可用时返回 available=false + hint。
   */
  overview: (target = {}, options) =>
    handleResponse(
      http.get("/monitor/overview", { params: monitorTargetParams(target) }),
      options
    ),

  /** GET /api/monitor/traffic —— 单个代理的按天流量趋势（带上目标，否则会去问本机实例） */
  traffic: ({ name, ...target }, options) =>
    handleResponse(
      http.get("/monitor/traffic", { params: { name, ...monitorTargetParams(target) } }),
      options
    ),
};

/* ==================== 远程 frps 面板（远程端，密码不回传） ==================== */
export const MonitorRemoteApi = {
  /** GET /api/monitor/remotes —— 全部远程端 */
  list: (options) => handleResponse(http.get("/monitor/remotes"), options),

  /** POST /api/monitor/remotes —— 新增远程端 */
  create: (payload, options) => handleResponse(http.post("/monitor/remotes", payload), options),

  /** PUT /api/monitor/remotes/{id} —— 编辑（密码留空 = 不修改） */
  update: (id, payload, options) =>
    handleResponse(http.put(`/monitor/remotes/${id}`, payload), options),

  /** DELETE /api/monitor/remotes/{id} —— 删除 */
  remove: (id, options) => handleResponse(http.delete(`/monitor/remotes/${id}`), options),

  /** POST /api/monitor/remotes/test —— 测试连接（失败也回 ok:false + 原因，不抛异常） */
  test: (payload, options) => handleResponse(http.post("/monitor/remotes/test", payload), options),
};

/* ==================== 运行管理（启动/停止 frps·frpc 进程） ==================== */
export const RuntimeApi = {
  /** GET /api/runtime/list —— 运行中 + 最近结束的实例 */
  list: (options) => handleResponse(http.get("/runtime/list"), options),

  /** GET /api/runtime/candidates —— 某角色下可启动的档案（含不可启动原因） */
  candidates: ({ role } = {}, options) =>
    handleResponse(
      http.get("/runtime/candidates", { params: role ? { role } : {} }),
      options
    ),

  /** POST /api/runtime/start —— 启动一个档案；失败会带回日志尾巴 */
  start: ({ profileId }, options) =>
    handleResponse(http.post("/runtime/start", { profileId }, { timeout: 30000 }), options),

  /** POST /api/runtime/stop —— 停止一个实例（force=true 直接强杀） */
  stop: ({ instanceId, force = false }, options) =>
    handleResponse(http.post("/runtime/stop", { instanceId, force }, { timeout: 60000 }), options),

  /** POST /api/runtime/stop-all —— 一键停止全部 */
  stopAll: (options) =>
    handleResponse(http.post("/runtime/stop-all", {}, { timeout: 60000 }), options),

  /** GET /api/runtime/log/{id} —— 日志尾巴（默认 200 行） */
  log: ({ instanceId, lines = 200 }, options) =>
    handleResponse(http.get(`/runtime/log/${instanceId}`, { params: { lines } }), options),
};

export default http;
