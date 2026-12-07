<script setup>
/**
 * 托管配置查看器（只读摘要）。
 *
 * 展示什么：这份「表单生成」的配置**生成了什么结果**——frpc 展示已添加的代理清单
 * （类型 / 名称 / 本地 → 远端），frps 展示关键配置摘要（监听端口 / 面板 / 域名 / token 状态）。
 *
 * 为什么不再展示 JSON 原文：网页里本来就不允许手写 JSON（要改就重新用表单），
 * 一段只读的 JSON 除了吓人没什么用；真想看原文，在概览或档案卡片点「配置」有完整预览。
 *
 * 数据仍是 JSON 文本（modelValue），保存时由父组件解析后提交——本组件只负责展示与校验。
 *
 * @author BREEZE
 */
import { computed, ref } from "vue";
import AppIcon from "@/components/common/AppIcon.vue";
import { ProfileApi } from "@/util/ApiUtils";

const props = defineProps({
  role: { type: String, required: true },
  /** 配置 JSON 文本（由表单生成器回填） */
  modelValue: { type: String, default: "" },
  /** 只读展示（当前调用方固定只读；保留用于文案区分） */
  readonly: { type: Boolean, default: false },
});

const emit = defineEmits(["error"]);

const validating = ref(false);
/** 校验通过标记：只在本次校验成功后显示，改动后（重新生成）自然失效 */
const validated = ref(false);
const errors = ref([]);

/** 代理类型展示名 */
const TYPE_LABELS = {
  tcp: "TCP",
  udp: "UDP",
  http: "HTTP",
  https: "HTTPS",
  stcp: "STCP",
  xtcp: "XTCP",
  sudp: "SUDP",
  tcpmux: "TCPMUX",
};

const isFrps = computed(() => props.role === "frps");

/** 是否还没有任何配置内容 */
const isEmpty = computed(() => !(props.modelValue || "").trim());

/** 解析后的配置；无法解析返回 null（历史脏数据） */
const parsed = computed(() => {
  if (isEmpty.value) {
    return null;
  }
  try {
    const value = JSON.parse(props.modelValue);
    return value && typeof value === "object" && !Array.isArray(value) ? value : null;
  } catch {
    return null;
  }
});

/** frpc：已添加的代理 */
const proxies = computed(() =>
  Array.isArray(parsed.value?.proxies) ? parsed.value.proxies : []
);

/** frps：关键配置摘要 chips */
const summaryChips = computed(() => {
  const config = parsed.value || {};
  const chips = [];
  if (config.bindPort) {
    chips.push({ key: "bindPort", label: `监听端口 ${config.bindPort}` });
  }
  if (config.webServer?.port) {
    const auth = config.webServer.user ? "· 已鉴权" : "· 未鉴权";
    chips.push({ key: "panel", label: `面板 ${config.webServer.port} ${auth}` });
  }
  if (config.vhostHTTPPort) {
    chips.push({ key: "http", label: `HTTP ${config.vhostHTTPPort}` });
  }
  if (config.vhostHTTPSPort) {
    chips.push({ key: "https", label: `HTTPS ${config.vhostHTTPSPort}` });
  }
  if (config.subDomainHost) {
    chips.push({ key: "sub", label: `子域名 ${config.subDomainHost}` });
  }
  chips.push({
    key: "token",
    label: config.auth?.token ? "已设置 token" : "未设置 token",
  });
  return chips;
});

/** 说明文案：告诉用户这里显示的是什么、去哪儿看完整配置 */
const hint = computed(() =>
  isFrps.value
    ? "以下是这份配置的要点摘要；保存后会写成 JSON 配置文件供 frps 读取，想看完整内容可保存后在卡片上点「配置」。"
    : "以下是这份配置里已添加的代理；保存后会写成 JSON 配置文件供 frpc 读取，想看完整内容可保存后在卡片上点「配置」。"
);

/** 类型展示名 */
function typeLabel(type) {
  const value = String(type || "tcp").toLowerCase();
  return TYPE_LABELS[value] || value.toUpperCase();
}

/** 本地地址：localIP:localPort */
function localText(proxy) {
  return `${proxy.localIP || "127.0.0.1"}:${proxy.localPort ?? "-"}`;
}

/** 远端入口：端口类看 remotePort，域名类看 customDomains */
function targetText(proxy) {
  if (proxy.remotePort) {
    return `远端 ${proxy.remotePort}`;
  }
  if (Array.isArray(proxy.customDomains)) {
    return proxy.customDomains.join(", ") || "—";
  }
  return proxy.customDomains || "—";
}

/**
 * 校验配置（调用后端语义校验）。
 * 只回显错误/通过状态：不再展示"将写入的配置文件"原文。
 */
async function handleValidate() {
  if (!parsed.value) {
    errors.value = ["配置内容无法解析为 JSON，请重新用「表单生成」生成一份"];
    return;
  }
  validating.value = true;
  validated.value = false;
  errors.value = [];
  try {
    const result = await ProfileApi.validateConfig(
      { role: props.role, config: parsed.value },
      { silent: true }
    );
    errors.value = result?.errors || [];
    validated.value = errors.value.length === 0;
  } catch (error) {
    emit("error", error?.message || "配置校验失败");
  } finally {
    validating.value = false;
  }
}

/** 解析当前配置（父组件保存前调用，校验 JSON 合法性） */
function parseConfig() {
  if (!parsed.value) {
    errors.value = ["配置内容为空或不是合法的 JSON 对象"];
    return null;
  }
  return parsed.value;
}

defineExpose({ parseConfig });
</script>

<template>
  <div class="managed">
    <div class="managed__head">
      <p class="managed__hint">{{ hint }}</p>
      <div class="managed__actions">
        <n-button
          size="small"
          secondary
          :loading="validating"
          :disabled="isEmpty"
          @click="handleValidate"
        >
          <template #icon><app-icon name="shield" :size="15" /></template>
          校验配置
        </n-button>
      </div>
    </div>

    <p v-if="isEmpty" class="managed__empty">
      还没有配置内容：点上方「表单生成」按提示填写后应用。
    </p>

    <n-alert v-else-if="!parsed" type="warning" :bordered="false">
      配置内容无法解析，请重新用「表单生成」生成一份。
    </n-alert>

    <!-- frps：关键配置摘要 -->
    <div v-else-if="isFrps" class="managed__chips">
      <span v-for="chip in summaryChips" :key="chip.key" class="managed__chip">
        {{ chip.label }}
      </span>
    </div>

    <!-- frpc：已添加的代理 -->
    <div v-else class="proxy-list">
      <p v-if="!proxies.length" class="managed__empty">
        这份配置里还没有代理，点上方「表单生成」添加代理规则。
      </p>
      <div v-for="(proxy, index) in proxies" :key="index" class="proxy-item">
        <span class="proxy-item__index">#{{ index + 1 }}</span>
        <span class="proxy-item__type">{{ typeLabel(proxy.type) }}</span>
        <span class="proxy-item__name">{{ proxy.name || "未命名代理" }}</span>
        <span class="proxy-item__flow mono">{{ localText(proxy) }} → {{ targetText(proxy) }}</span>
        <span v-if="proxy.remark" class="proxy-item__remark">{{ proxy.remark }}</span>
      </div>
    </div>

    <n-alert v-if="errors.length" type="error" :bordered="false" class="managed__alert">
      <ul class="managed__errors">
        <li v-for="item in errors" :key="item">{{ item }}</li>
      </ul>
    </n-alert>

    <n-alert v-if="validated" type="success" :bordered="false" class="managed__alert">
      校验通过：这份配置可以正常写入并运行。
    </n-alert>
  </div>
</template>

<style scoped>
.managed {
  display: flex;
  flex-direction: column;
  gap: var(--sp-3);
  margin-bottom: var(--sp-4);
}

.managed__head {
  display: flex;
  flex-wrap: wrap;
  gap: var(--sp-2);
  align-items: center;
  justify-content: space-between;
}

.managed__hint {
  flex: 1 1 260px;
  margin: 0;
  font-size: var(--fs-xs);
  line-height: 1.6;
  color: var(--c-text-muted);
}

.managed__actions {
  display: flex;
  gap: var(--sp-2);
}

.managed__empty {
  margin: 0;
  padding: var(--sp-4);
  text-align: center;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
  border: 1px dashed var(--c-border);
  border-radius: var(--r-sm);
  background: var(--c-surface-soft);
}

/* frps 摘要 chips */
.managed__chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.managed__chip {
  padding: 3px 9px;
  border-radius: var(--r-xs);
  background: var(--c-brand-050);
  border: 1px solid var(--c-border);
  font-size: var(--fs-xs);
  color: var(--c-brand-700);
}

/* frpc 代理清单 */
.proxy-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.proxy-item {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border: 1px solid var(--c-border);
  border-radius: var(--r-sm);
  background: var(--c-surface-soft);
  font-size: var(--fs-xs);
}

.proxy-item__index {
  color: var(--c-text-muted);
  font-family: var(--font-mono);
}

.proxy-item__type {
  padding: 1px 7px;
  border-radius: var(--r-xs);
  background: var(--c-surface);
  border: 1px solid var(--c-border);
  font-size: 11px;
  color: var(--c-text-secondary);
}

.proxy-item__name {
  font-weight: 600;
  color: var(--c-brand-700);
}

.proxy-item__flow {
  color: var(--c-text-secondary);
}

.proxy-item__remark {
  margin-left: auto;
  color: var(--c-text-muted);
}

.managed__alert {
  border-radius: var(--r-md);
}

.managed__errors {
  padding-left: var(--sp-3);
  list-style: disc;
  font-size: var(--fs-xs);
  line-height: 1.7;
  color: var(--c-danger);
}
</style>
