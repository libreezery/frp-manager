<script setup>
/**
 * 表单配置弹窗：按角色用表单填写，实时生成 JSON 配置。**新增和编辑共用同一个表单**。
 *
 * 流程：
 * 1) 打开时若传了 initialConfig（编辑已有档案），先把它反向映射回表单各字段；
 * 2) 填表单 → 「校验配置」→ 后端语义校验，回显错误（**不展示 JSON 原文**，摘要看档案表单里的代理清单）；
 * 3) 三个出口：「应用到档案表单」（把生成的配置回填给档案表单）、「复制 JSON」、「保存到配置库」；
 * 4) 保存到配置库后，这份配置会成为一个 JSON 文件，后续可随时从库中取用与切换。
 *
 * 关键取舍：应用回填时**以原配置为底**合并，只覆盖表单能管的字段
 * （frps: bindPort/webServer.port/auth.token；frpc: serverAddr/serverPort/proxies/auth.token），
 * 表单没覆盖的字段（log / transport / proxy 的 healthCheck 等）原样保留，避免「改一下就丢字段」。
 *
 * —— 分区索引 ——
 * 状态与初始值 —— 约 30-85 —— validating/validated/errors/libraryName、proxyTypes、form
 * 代理行工具   —— 约 86-132 —— newProxy / addProxy / removeProxy
 * 构造 JSON     —— 约 133-156 —— toProxy / buildConfig / configJson
 * 校验与保存   —— 约 157-217 —— handleValidate / copyJson / saveToLibrary / applyToProfile
 * 模板         —— 约 220-356 —— 基础字段 / 代理行 / 校验 / 保存条 / 页脚
 * 样式         —— 约 357-523
 */
import { computed, reactive, ref, watch } from "vue";
import AppIcon from "@/components/common/AppIcon.vue";
import { ConfigLibraryApi, ProfileApi } from "@/util/ApiUtils";
import { notifySuccess } from "@/util/notify";

const props = defineProps({
  show: { type: Boolean, default: false },
  role: { type: String, required: true },
  /** 编辑已有档案时传入当前配置对象（新增时为 null）：据此预填表单并保留未覆盖字段 */
  initialConfig: { type: Object, default: null },
});

const emit = defineEmits(["update:show", "apply", "saved"]);

const validating = ref(false);
const savingItem = ref(false);
const errors = ref([]);
/** 本次校验是否通过（表单再改一下就失效） */
const validated = ref(false);
const libraryName = ref("");
const errorMessage = ref("");
/** 编辑时的原始配置（合并基底）；新增时为 null */
const baseConfig = ref(null);

/** 表单能管的顶层字段，其余字段原样保留并提示 */
const MANAGED_KEYS = {
  frps: ["bindPort", "webServer", "auth"],
  frpc: ["serverAddr", "serverPort", "proxies", "auth"],
};

const proxyTypes = [
  { label: "TCP", value: "tcp" },
  { label: "UDP", value: "udp" },
  { label: "HTTP", value: "http" },
  { label: "HTTPS", value: "https" },
  { label: "STCP", value: "stcp" },
  { label: "XTCP", value: "xtcp" },
  { label: "SUDP", value: "sudp" },
  { label: "TCPMUX", value: "tcpmux" },
];

const form = reactive({
  // frps
  bindPort: 7000,
  dashboardPort: null,
  // frps 面板账号（监控用；frp 允许匿名面板，两栏可都空）
  panelUser: "",
  panelPassword: "",
  // frpc
  serverAddr: "127.0.0.1",
  serverPort: 7000,
  // 公共
  token: "",
  proxies: [],
});

const isFrps = computed(() => props.role === "frps");
const roleLabel = computed(() => (isFrps.value ? "服务端 frps" : "客户端 frpc"));

/** 打开时重置表单，并按角色给出合理初值 */
watch(
  () => props.show,
  (visible) => {
    if (!visible) {
      return;
    }
    errors.value = [];
    validated.value = false;
    errorMessage.value = "";
    libraryName.value = `${props.role}-${new Date().toISOString().slice(5, 16).replace(/[:T]/g, "")}`;
    fillFromConfig(props.initialConfig);
  },
  { immediate: true }
);

/* ==================== 配置 → 表单（编辑模式） ==================== */

/** 深拷贝（配置是纯 JSON，序列化足够） */
function deepClone(value) {
  return value ? JSON.parse(JSON.stringify(value)) : null;
}

/** 取出对象里「表单不管」的字段，应用时原样合并回去 */
function pickExtras(source, managedKeys) {
  if (!source || typeof source !== "object") {
    return null;
  }
  const extras = {};
  Object.keys(source).forEach((key) => {
    if (!managedKeys.includes(key)) {
      extras[key] = source[key];
    }
  });
  return Object.keys(extras).length ? extras : null;
}

/** 配置里的一条 proxy → 表单行（未建模字段放进 _extra 留着） */
function toRow(proxy) {
  const row = newProxy(proxy?.type);
  row.name = proxy?.name || row.name;
  row.type = proxy?.type || "tcp";
  row.localIP = proxy?.localIP || "127.0.0.1";
  row.localPort = proxy?.localPort ?? 22;
  row.remotePort = proxy?.remotePort ?? null;
  row.customDomains = Array.isArray(proxy?.customDomains) ? proxy.customDomains.join(", ") : "";
  row.remark = proxy?.remark || "";
  row._extra = pickExtras(proxy, ["name", "type", "localIP", "localPort", "remotePort", "customDomains", "remark"]);
  return row;
}

/**
 * 用配置预填表单：编辑已有档案时走这里，新增时等同于清空并给默认值。
 * 识别不出内容（null/非对象）就当新增处理。
 */
function fillFromConfig(config) {
  const parsed = config && typeof config === "object" && !Array.isArray(config) ? deepClone(config) : null;
  baseConfig.value = parsed;

  form.bindPort = Number(parsed?.bindPort) || 7000;
  form.dashboardPort = parsed?.webServer?.port ? Number(parsed.webServer.port) : null;
  form.panelUser = parsed?.webServer?.user || "";
  form.panelPassword = parsed?.webServer?.password || "";
  form.serverAddr = parsed?.serverAddr || "127.0.0.1";
  form.serverPort = Number(parsed?.serverPort) || 7000;
  form.token = parsed?.auth?.token || "";

  if (isFrps.value) {
    form.proxies = [];
  } else if (Array.isArray(parsed?.proxies) && parsed.proxies.length) {
    form.proxies = parsed.proxies.map((proxy) => toRow(proxy));
  } else {
    form.proxies = [newProxy("tcp")];
  }
}

/** 表单未覆盖、应用时会被原样保留的顶层字段（用于界面提示） */
const preservedKeys = computed(() => {
  const base = baseConfig.value;
  if (!base) {
    return [];
  }
  const managed = isFrps.value ? MANAGED_KEYS.frps : MANAGED_KEYS.frpc;
  return Object.keys(base).filter((key) => !managed.includes(key));
});

/** 新建一条代理行 */
function newProxy(type) {
  return {
    name: `proxy-${Math.random().toString(36).slice(2, 6)}`,
    type: type || "tcp",
    localIP: "127.0.0.1",
    localPort: 22,
    remotePort: 6000,
    customDomains: "",
    remark: "",
    /** 表单未建模的原始字段（编辑时保留，应用时合并回去） */
    _extra: null,
  };
}

/** 添加代理行 */
function addProxy() {
  form.proxies.push(newProxy());
}

/** 移除代理行 */
function removeProxy(index) {
  form.proxies.splice(index, 1);
}

/** 代理行 → 配置对象（空值不写入，避免渲染出空字段） */
function toProxy(row) {
  // 以行上保留的原始字段为底，表单字段覆盖其上（顺序不能反，否则会丢手工加的高级项）
  const proxy = { ...(row._extra || {}) };
  proxy.name = (row.name || "").trim();
  proxy.type = row.type;
  proxy.localIP = (row.localIP || "").trim() || "127.0.0.1";
  proxy.localPort = Number(row.localPort);
  if (row.remotePort) {
    proxy.remotePort = Number(row.remotePort);
  }
  const domains = (row.customDomains || "")
    .split(/[,，\s]+/)
    .map((item) => item.trim())
    .filter(Boolean);
  if (domains.length) {
    proxy.customDomains = domains;
  }
  if ((row.remark || "").trim()) {
    proxy.remark = row.remark.trim();
  }
  return proxy;
}

/** 表单 → 配置 JSON 对象 */
function buildConfig() {
  // 以原配置为底：表单没覆盖的字段（log/transport/…）自动保留下来
  const config = deepClone(baseConfig.value) || {};
  if (isFrps.value) {
    config.bindPort = Number(form.bindPort);
    if (form.dashboardPort) {
      config.webServer = { ...(config.webServer || {}), port: Number(form.dashboardPort) };
    } else if (config.webServer) {
      delete config.webServer.port;
    }
    // 面板账号：
    // 为什么成对处理：frp 只要 user 有值就要校验密码，单填一半会让面板登录失败（监控采集不到）
    if ((form.panelUser || "").trim()) {
      config.webServer = config.webServer || {};
      config.webServer.user = form.panelUser.trim();
      config.webServer.password = (form.panelPassword || "").trim();
    } else if (config.webServer) {
      delete config.webServer.user;
      delete config.webServer.password;
    }
    if (config.webServer && !Object.keys(config.webServer).length) {
      delete config.webServer;
    }
  } else {
    config.serverAddr = (form.serverAddr || "").trim();
    config.serverPort = Number(form.serverPort);
  }
  if ((form.token || "").trim()) {
    config.auth = { ...(config.auth || {}), token: form.token.trim() };
  } else if (config.auth) {
    delete config.auth.token;
    if (!Object.keys(config.auth).length) {
      delete config.auth;
    }
  }
  if (!isFrps.value) {
    if (form.proxies.length) {
      config.proxies = form.proxies.map(toProxy);
    } else {
      delete config.proxies;
    }
  }
  return config;
}

/** 当前生成的 JSON 文本（美化输出，用于复制与回填档案表单） */
const configJson = computed(() => JSON.stringify(buildConfig(), null, 2));

// 表单改了就清掉「校验通过」标记，避免提示与实际内容不一致
watch(configJson, () => {
  validated.value = false;
});

/** 校验表单（只回显错误/通过，不展示 JSON 原文） */
async function handleValidate() {
  validating.value = true;
  validated.value = false;
  errorMessage.value = "";
  try {
    const result = await ProfileApi.validateConfig(
      { role: props.role, config: buildConfig() },
      { silent: true }
    );
    errors.value = result?.errors || [];
    validated.value = errors.value.length === 0;
  } catch (error) {
    errorMessage.value = error?.message || "校验失败";
  } finally {
    validating.value = false;
  }
}

/** 复制 JSON 到剪贴板（去掉 remark：这是管理台备注，frp 严格解析会报 unknown field） */
async function copyJson() {
  try {
    await navigator.clipboard.writeText(JSON.stringify(frpReady(buildConfig()), null, 2));
    notifySuccess("已复制可直接给 frp 使用的配置 JSON（管理台备注 remark 不会复制）");
  } catch {
    errorMessage.value = "复制失败：浏览器不允许访问剪贴板（非 HTTPS 时常见），可改用「应用到档案表单」";
  }
}

/**
 * 去掉管理台自用的代理备注：代理条目里的 `remark` 只存库里（表单回填用），
 * frp v0.52+ 读配置是严格解析的，多一个未知字段就直接报
 * `unmarshal ProxyConfig error: json: unknown field "remark"`。后端写盘时也会再洗一遍。
 */
function frpReady(config) {
  const copy = JSON.parse(JSON.stringify(config || {}));
  for (const key of ["proxies", "visitors"]) {
    if (Array.isArray(copy[key])) {
      copy[key] = copy[key].map((item) => {
        if (!item || typeof item !== "object") {
          return item;
        }
        const rest = { ...item };
        delete rest.remark;
        return rest;
      });
    }
  }
  return copy;
}

/** 保存到配置库（后端会再校验一次，确保存进去的能用） */
async function saveToLibrary() {
  if (!libraryName.value.trim()) {
    errorMessage.value = "请填写这份配置的名称";
    return;
  }
  savingItem.value = true;
  errorMessage.value = "";
  try {
    const item = await ConfigLibraryApi.save(
      { role: props.role, name: libraryName.value.trim(), config: buildConfig() },
      { silent: true }
    );
    notifySuccess(`已保存到配置库：${item?.name || item?.fileName}`);
    emit("saved", item);
  } catch (error) {
    errorMessage.value = error?.message || "保存到配置库失败";
  } finally {
    savingItem.value = false;
  }
}

/** 把生成的 JSON 回填到档案表单 */
function applyToProfile() {
  emit("apply", configJson.value);
  notifySuccess("配置已填入档案表单");
  emit("update:show", false);
}

/** 关闭弹窗 */
function close() {
  emit("update:show", false);
}
</script>

<template>
  <n-modal
    :show="show"
    preset="card"
    :style="{ width: '760px', maxWidth: '96vw' }"
    :title="`${initialConfig ? '表单编辑配置' : '表单生成配置'} · ${roleLabel}`"
    :bordered="false"
    @update:show="(value) => emit('update:show', value)"
  >
    <p class="gen-hint">
      {{ initialConfig
        ? "已把当前配置载入表单，改完点下方「应用到档案表单」即可；表单没覆盖的字段会原样保留。"
        : "填写下面的表单即可生成 JSON 配置；可「应用到档案表单」直接使用，也可保存到配置库，之后随时取用切换。" }}
    </p>

    <n-alert v-if="preservedKeys.length" type="info" :bordered="false" class="gen-preserved">
      这些字段表单不涉及，应用时会原样保留：<b>{{ preservedKeys.join("、") }}</b>
    </n-alert>

    <n-form label-placement="top" size="small">
      <!-- ==================== 基础字段 ==================== -->
      <div class="gen-grid">
        <template v-if="isFrps">
          <n-form-item label="bindPort（服务监听端口）">
            <n-input-number v-model:value="form.bindPort" :min="1" :max="65535" class="gen-full" />
          </n-form-item>
          <n-form-item label="dashboard 面板端口（可空）">
            <n-input-number v-model:value="form.dashboardPort" :min="1" :max="65535" clearable class="gen-full" />
          </n-form-item>
          <n-form-item label="面板用户名（可空）">
            <n-input v-model:value="form.panelUser" placeholder="webServer.user，用于访问监控面板" />
          </n-form-item>
          <n-form-item label="面板密码（可空）">
            <n-input
              v-model:value="form.panelPassword"
              type="password"
              show-password-on="click"
              placeholder="webServer.password，与用户名成对填写"
            />
          </n-form-item>
        </template>

        <template v-else>
          <n-form-item label="serverAddr（frps 地址）">
            <n-input v-model:value="form.serverAddr" placeholder="域名或 IP" />
          </n-form-item>
          <n-form-item label="serverPort（frps 端口）">
            <n-input-number v-model:value="form.serverPort" :min="1" :max="65535" class="gen-full" />
          </n-form-item>
        </template>

        <n-form-item label="auth.token（可空）" class="gen-span-2">
          <n-input v-model:value="form.token" placeholder="与服务端一致的鉴权 token" />
        </n-form-item>
      </div>

      <!-- ==================== 代理列表（仅 frpc） ==================== -->
      <template v-if="!isFrps">
        <div class="gen-section">
          <span>代理列表</span>
          <n-button size="tiny" secondary @click="addProxy">
            <template #icon><app-icon name="check" :size="13" /></template>
            添加代理
          </n-button>
        </div>

        <p v-if="!form.proxies.length" class="gen-empty">还没有代理，点右上角「添加代理」。</p>

        <div v-for="(row, index) in form.proxies" :key="index" class="proxy-row">
          <div class="proxy-row__head">
            <span class="proxy-row__index">#{{ index + 1 }}</span>
            <n-button size="tiny" quaternary type="error" @click="removeProxy(index)">移除</n-button>
          </div>
          <div class="proxy-row__grid">
            <n-input v-model:value="row.name" placeholder="名称" size="small" />
            <n-select v-model:value="row.type" :options="proxyTypes" size="small" />
            <n-input v-model:value="row.localIP" placeholder="本地 IP" size="small" />
            <n-input-number v-model:value="row.localPort" :min="1" :max="65535" placeholder="本地端口" size="small" />
            <n-input-number
              v-if="row.type === 'tcp' || row.type === 'udp' || row.type === 'sudp'"
              v-model:value="row.remotePort"
              :min="1"
              :max="65535"
              placeholder="远端端口"
              size="small"
            />
            <n-input
              v-else-if="row.type === 'http' || row.type === 'https' || row.type === 'tcpmux'"
              v-model:value="row.customDomains"
              placeholder="域名（逗号分隔）"
              size="small"
            />
            <n-input v-model:value="row.remark" placeholder="备注（可空）" size="small" />
          </div>
        </div>
      </template>

      <div class="gen-actions">
        <n-button size="small" secondary :loading="validating" @click="handleValidate">
          <template #icon><app-icon name="shield" :size="15" /></template>
          校验配置
        </n-button>
        <n-button size="small" quaternary @click="copyJson">
          <template #icon><app-icon name="file" :size="15" /></template>
          复制 JSON
        </n-button>
      </div>

      <n-alert v-if="errors.length" type="error" :bordered="false" class="gen-alert">
        <ul class="gen-errors">
          <li v-for="item in errors" :key="item">{{ item }}</li>
        </ul>
      </n-alert>

      <n-alert v-else-if="validated" type="success" :bordered="false" class="gen-alert">
        校验通过：这份配置可以应用到档案或存进配置库。
      </n-alert>

      <!-- ==================== 保存到配置库 ==================== -->
      <div class="gen-save">
        <n-input v-model:value="libraryName" placeholder="这份配置的名称（会成为配置库里的文件名）" size="small" />
        <n-button size="small" type="primary" secondary :loading="savingItem" @click="saveToLibrary">
          保存到配置库
        </n-button>
      </div>

      <n-alert v-if="errorMessage" type="error" :bordered="false" class="gen-alert">
        {{ errorMessage }}
      </n-alert>
    </n-form>

    <template #footer>
      <div class="gen-footer">
        <span class="gen-footer__tip">
          <app-icon name="info" :size="13" />
          配置库中的配置会保存在本机 data/configs/library 目录下
        </span>
        <div class="gen-footer__buttons">
          <n-button quaternary @click="close">关闭</n-button>
          <n-button type="primary" strong @click="applyToProfile">应用到档案表单</n-button>
        </div>
      </div>
    </template>
  </n-modal>
</template>

<style scoped>
.gen-hint {
  margin-bottom: var(--sp-4);
  font-size: var(--fs-sm);
  color: var(--c-text-secondary);
}

/* 编辑模式：表单不涉及的字段会被原样保留，这里提前告知 */
.gen-preserved {
  margin-bottom: var(--sp-3);
  border-radius: var(--r-sm);
  font-size: var(--fs-xs);
}

.gen-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 var(--sp-4);
}

.gen-span-2 {
  grid-column: span 2;
}

.gen-full {
  width: 100%;
}

.gen-section {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: var(--sp-2) 0 var(--sp-2);
  padding-bottom: 6px;
  border-bottom: 1px solid var(--c-divider);
  font-size: var(--fs-sm);
  font-weight: 600;
  color: var(--c-text-secondary);
}

.gen-empty {
  padding: var(--sp-3);
  border-radius: var(--r-sm);
  background: var(--c-surface-soft);
  border: 1px dashed var(--c-border);
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
  text-align: center;
}

.proxy-row {
  margin-bottom: var(--sp-2);
  padding: var(--sp-2) var(--sp-3) var(--sp-3);
  border-radius: var(--r-md);
  border: 1px solid var(--c-border);
  background: var(--c-surface-soft);
}

.proxy-row__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;
}

.proxy-row__index {
  font-family: var(--font-mono);
  font-size: var(--fs-xs);
  color: var(--c-brand-600);
}

.proxy-row__grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--sp-2);
}

.gen-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--sp-2);
  margin-top: var(--sp-3);
}

.gen-alert {
  margin-top: var(--sp-3);
  border-radius: var(--r-md);
}

.gen-errors {
  padding-left: var(--sp-3);
  list-style: disc;
  font-size: var(--fs-xs);
  line-height: 1.7;
  color: var(--c-danger);
}

.gen-save {
  display: flex;
  gap: var(--sp-2);
  align-items: center;
  margin-top: var(--sp-4);
  padding-top: var(--sp-3);
  border-top: 1px solid var(--c-divider);
}

.gen-save :deep(.n-input) {
  flex: 1 1 auto;
}

.gen-footer {
  display: flex;
  flex-wrap: wrap;
  gap: var(--sp-3);
  align-items: center;
  justify-content: space-between;
}

.gen-footer__tip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

.gen-footer__buttons {
  display: flex;
  gap: var(--sp-2);
  margin-left: auto;
}

@media (max-width: 640px) {
  .gen-grid,
  .proxy-row__grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .gen-span-2 {
    grid-column: span 1;
  }
}
</style>
