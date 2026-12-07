/**
 * 登录态管理（不引入 pinia：只有一份全局状态，reactive 足够）。
 * 职责：
 * 1) 首屏探明后端是否已初始化（决定进 setup 还是 login）；
 * 2) 登录 / 初始化 / 退出；
 * 3) 供路由守卫与页面读取的只读快照。
 */
import { computed, reactive } from "vue";
import { AuthApi } from "./ApiUtils";
import { clearToken, getToken, setToken } from "./token";

export const authState = reactive({
  /** 是否已完成一次首屏探测 */
  ready: false,
  /** 后端是否已初始化过管理员账号 */
  initialized: false,
  /** 当前是否已登录 */
  loggedIn: false,
  /** 当前用户 { id, username, createdAt, lastLoginAt } */
  user: null,
  /** 后端不可达（用于登录页展示排障提示） */
  offline: false,
  offlineMessage: "",
});

/** 展示名：优先昵称，其次用户名（顶栏 / 侧栏 / 问候语统一用它） */
export const currentDisplayName = computed(
  () => authState.user?.displayName || authState.user?.username || "管理员"
);

let bootPromise = null;

/**
 * 确保首屏状态已探测；force=true 时强制重探（用于「重试连接」）。
 * 并发调用共享同一个 Promise，避免重复请求。
 */
export function ensureAuthState({ force = false } = {}) {
  if (authState.ready && !force) {
    return Promise.resolve(authState);
  }
  if (!bootPromise || force) {
    bootPromise = bootstrap();
  }
  return bootPromise;
}

/** 真正的探测逻辑：先问初始化状态，再验证本地 token 是否仍有效 */
async function bootstrap() {
  authState.offline = false;
  authState.offlineMessage = "";
  try {
    const status = await AuthApi.status({ silent: true });
    authState.initialized = Boolean(status?.initialized);
    if (authState.initialized && getToken()) {
      try {
        authState.user = await AuthApi.me({ silent: true });
        authState.loggedIn = true;
      } catch {
        // token 过期或后端已重置：清掉本地 token，回到登录页
        clearToken();
        authState.user = null;
        authState.loggedIn = false;
      }
    } else {
      authState.loggedIn = false;
    }
  } catch (error) {
    authState.offline = true;
    authState.offlineMessage = error?.message || "无法连接服务";
    authState.loggedIn = false;
  } finally {
    authState.ready = true;
  }
  return authState;
}

/** 账号密码登录：成功后落 token 并切换为已登录态 */
export async function loginWithPassword(username, password) {
  const result = await AuthApi.login({ username, password }, { silent: true });
  setToken(result?.token || "");
  authState.user = result?.user || null;
  authState.loggedIn = true;
  authState.initialized = true;
  authState.offline = false;
  return authState.user;
}

/** 首次初始化管理员账号（可带昵称）：成功后自动进入已登录态，省去二次输入密码 */
export async function setupAccount(username, password, displayName = "") {
  const result = await AuthApi.setup({ username, password, displayName }, { silent: true });
  setToken(result?.token || "");
  authState.user = result?.user || null;
  authState.loggedIn = true;
  authState.initialized = true;
  authState.offline = false;
  return authState.user;
}

/** 修改账号资料：成功后同步本地用户信息 */
export async function updateAccount({ username, displayName }) {
  const user = await AuthApi.updateProfile({ username, displayName }, { silent: true });
  authState.user = user;
  return user;
}

/** 修改密码：成功后本地登录态保持不变（后端只注销其它会话） */
export async function changePassword({ currentPassword, newPassword }) {
  await AuthApi.changePassword({ currentPassword, newPassword }, { silent: true });
}

/** 退出登录：尽力通知后端销毁会话，无论成败都清本地态 */
export async function logout() {
  try {
    await AuthApi.logout({ silent: true });
  } catch {
    /* 后端不可达也要允许本地退出 */
  }
  clearToken();
  authState.loggedIn = false;
  authState.user = null;
}

/** 仅清本地登录态（token 失效时由 401 处理器调用，不再请求后端） */
export function resetLocalAuth() {
  clearToken();
  authState.loggedIn = false;
  authState.user = null;
}
