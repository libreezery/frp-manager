<script setup>
/**
 * 运行监控页：读 frps 内置面板（webServer）的实时数据并画图。
 *
 * 为什么不做采样/存库：面板本身提供今日流量与当前连接数，/api/traffic/{name} 还有按天流量，
 * 已经够回答「谁在跑、跑了多少」；自建时序表要额外维护定时任务与清理策略，收益不成比例。
 *
 * 页面职责：
 * 1) 顶栏：监控目标切换（本机运行实例 / 已配置的远程端）、自动刷新开关、手动刷新；
 * 2) 不可用时把原因摊开（未运行 / 未开 webServer / 密码不对 / 连不上），并给「编辑配置」「检查远程端」入口；
 * 3) 可用时：统计卡 + 三张图（类型分布、今日流量 Top、单代理日流量趋势）+ 代理状态表。
 *
 * 目标键：下拉值是字符串键 `L:<profileId>`（本机实例）/ `R:<remoteId>`（远程端），
 * 因为两套 id 各自自增，不能混用同一个数值参数。
 *
 * 分区索引
 * 状态与派生 —— 约 30-115
 * 数据加载 —— 约 116-200
 * 自动刷新 —— 约 201-240
 * 模板 —— 约 245-360
 * 样式 —— 约 360-470
 */
import { computed, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { useRouter } from "vue-router";
import AppIcon from "@/components/common/AppIcon.vue";
import SectionCard from "@/components/common/SectionCard.vue";
import StatCard from "@/components/common/StatCard.vue";
import { MonitorApi } from "@/util/ApiUtils";
import { formatBytes, formatNumber } from "@/util/format";
import MonitorCharts from "./components/MonitorCharts.vue";
import ProxyStatTable from "./components/ProxyStatTable.vue";
import RemotePanelModal from "./components/RemotePanelModal.vue";

const router = useRouter();

/** 自动刷新间隔（毫秒）：面板数据本身秒级更新，20 秒足够，也不至于打太频繁 */
const REFRESH_INTERVAL = 20000;

const loading = ref(true);
const refreshing = ref(false);
const errorMessage = ref("");
const data = ref(null);
/** 当前监控目标（`L:<profileId>` 本机实例 / `R:<remoteId>` 远程端） */
const selectedTarget = ref("");
/** 远程端管理弹窗 */
const remoteModalVisible = ref(false);
const remoteEditId = ref(null);
/** 正在看趋势的代理名 */
const selectedProxyName = ref("");
const trend = ref(null);
const trendLoading = ref(false);
const autoRefresh = ref(true);
const updatedAt = ref("");

let timer = null;

/* ==================== 状态与派生 ==================== */

const available = computed(() => Boolean(data.value?.available));
const instances = computed(() => data.value?.instances || []);
const proxies = computed(() => data.value?.proxies || []);
const stats = computed(() => data.value?.stats || {});
const server = computed(() => data.value?.server || {});
const panelUrl = computed(() => data.value?.panelUrl || "");

/** 实例下拉选项：本机运行实例 + 已配置远程端，多目标时用来切换 */
const instanceOptions = computed(() =>
  instances.value.map((item) => ({
    label: instanceLabel(item),
    value: instanceKey(item),
  }))
);

/** 目标 → 下拉值 */
function instanceKey(item) {
  return item.kind === "REMOTE" ? `R:${item.remoteId}` : `L:${item.profileId}`;
}

/** 目标 → 下拉显示的文案（远程端带上地址，避免「同名不同机」选错） */
function instanceLabel(item) {
  if (item.kind === "REMOTE") {
    return `${item.profileName}（远程 ${item.panelUrl || ""}）`.trim();
  }
  return item.pid ? `${item.profileName}（PID ${item.pid}）` : item.profileName;
}

/** 下拉值 → 接口参数（remoteId / profileId 二选一） */
const targetParams = computed(() => {
  const [kind, id] = String(selectedTarget.value || "").split(":");
  if (!id) {
    return {};
  }
  return kind === "R" ? { remoteId: Number(id) } : { profileId: Number(id) };
});

/** 当前目标是不是远程端（不可用时决定提示哪个入口） */
const isRemoteTarget = computed(() => data.value?.kind === "REMOTE");

/** 面板上的 frps 版本等概要（面板未返回就不显示） */
const serverChips = computed(() => {
  const chips = [];
  if (server.value.version) {
    chips.push(`frps ${server.value.version}`);
  }
  if (server.value.bindPort) {
    chips.push(`bindPort ${server.value.bindPort}`);
  }
  if (server.value.vhostHTTPPort) {
    chips.push(`HTTP ${server.value.vhostHTTPPort}`);
  }
  if (server.value.vhostHTTPSPort) {
    chips.push(`HTTPS ${server.value.vhostHTTPSPort}`);
  }
  if (server.value.subdomainHost) {
    chips.push(`子域名 ${server.value.subdomainHost}`);
  }
  return chips;
});

/** 不可用时的下一步：面板没开/连不上→去改这套配置；远程端→去检查地址密码；连 frps 都没跑→去服务端管理 */
const canEditConfig = computed(() => !available.value && Boolean(data.value?.profileId));

/* ==================== 数据加载 ==================== */

/**
 * 拉监控总览。
 * silent=true 时不清空已有数据（自动刷新用），避免图表每 20 秒闪一下。
 */
async function loadOverview({ silent = false } = {}) {
  if (!silent) {
    loading.value = true;
  }
  refreshing.value = true;
  errorMessage.value = "";
  try {
    const result = await MonitorApi.overview(targetParams.value, { silent: true });
    data.value = result;
    const key = resultTargetKey(result);
    if (key) {
      selectedTarget.value = key;
    } else if (result && !result.available) {
      // 目标没了（实例停了 / 远程端被删）：清掉选择，下次刷新自动回默认目标
      selectedTarget.value = "";
    }
    updatedAt.value = new Date().toLocaleTimeString("zh-CN", { hour12: false });
    syncTrendSelection(result?.proxies || []);
  } catch (error) {
    errorMessage.value = error?.message || "加载监控数据失败";
  }
  loading.value = false;
  refreshing.value = false;
}

/** 后端返回的目标 → 下拉值（未选中/目标失效时返回空串） */
function resultTargetKey(result) {
  if (!result) {
    return "";
  }
  if (result.kind === "REMOTE" && result.remoteId != null) {
    return `R:${result.remoteId}`;
  }
  return result.profileId != null ? `L:${result.profileId}` : "";
}

/** 代理列表变了：用户选中的还在就保留，否则自动选第一个，保证趋势图有内容 */
function syncTrendSelection(list) {
  const exists = list.some((item) => item.name === selectedProxyName.value);
  if (exists) {
    return;
  }
  const first = list[0]?.name || "";
  selectedProxyName.value = first;
  trend.value = null;
  if (first) {
    loadTrend(first);
  }
}

/** 拉单个代理的日流量趋势 */
async function loadTrend(name) {
  selectedProxyName.value = name;
  trendLoading.value = true;
  try {
    trend.value = await MonitorApi.traffic(
      { name, ...targetParams.value },
      { silent: true }
    );
  } catch (error) {
    trend.value = null;
    errorMessage.value = error?.message || "加载流量趋势失败";
  } finally {
    trendLoading.value = false;
  }
}

/** 点表格里的代理 → 看它的趋势 */
function handleSelectProxy(proxy) {
  if (proxy?.name) {
    loadTrend(proxy.name);
  }
}

/** 切换监控目标：重新拉该目标的面板数据 */
function handleSwitchTarget(key) {
  selectedTarget.value = key;
  loadOverview();
}

/** 打开远程端配置（带 id 时直接进那条的编辑表单） */
function openRemotePanels(remoteId = null) {
  remoteEditId.value = typeof remoteId === "number" ? remoteId : null;
  remoteModalVisible.value = true;
}

/** 远程端增删改后：目标可能变了，重新拉总览 */
function handleRemoteChanged() {
  loadOverview({ silent: true });
}

/** 去编辑当前这套 frps 配置（面板没开时最可能的下一步） */
function editProfile() {
  const profileId = data.value?.profileId;
  if (profileId) {
    router.push({ name: "servers", query: { edit: String(profileId) } });
  }
}

/** 一套 frps 都没在跑：引导去服务端管理 */
function goServers() {
  router.push({ name: "servers" });
}

/* ==================== 自动刷新 ==================== */

/** 重建定时器：页面不可见时跳过（省掉后台标签页的无谓请求） */
function applyAutoRefresh() {
  clearTimer();
  if (!autoRefresh.value) {
    return;
  }
  timer = setInterval(() => {
    if (document.visibilityState === "visible" && !loading.value) {
      loadOverview({ silent: true });
    }
  }, REFRESH_INTERVAL);
}

/** 清定时器 */
function clearTimer() {
  if (timer) {
    clearInterval(timer);
    timer = null;
  }
}

watch(autoRefresh, applyAutoRefresh);

onMounted(() => {
  loadOverview();
  applyAutoRefresh();
});

onBeforeUnmount(clearTimer);
</script>

<template>
  <div class="monitor">
    <header class="monitor__head">
      <div>
        <h1 class="page-title">运行监控</h1>
        <p class="page-subtitle">
          数据来自 frps 内置面板（webServer），含代理在线状态、连接数与今日流量；
          本机运行实例与「远程端」（服务器 / docker 里的 frps）用同一套面板接口。
        </p>
      </div>
      <div class="monitor__tools">
        <n-select
          v-if="instanceOptions.length > 1"
          :value="selectedTarget"
          :options="instanceOptions"
          size="small"
          class="monitor__select"
          @update:value="handleSwitchTarget"
        />
        <n-button size="small" quaternary @click="openRemotePanels()">
          <template #icon><app-icon name="server" :size="15" /></template>
          远程端
        </n-button>
        <span class="monitor__auto">
          <n-switch v-model:value="autoRefresh" size="small" />
          自动刷新
        </span>
        <n-button size="small" secondary :loading="refreshing" @click="loadOverview()">
          <template #icon><app-icon name="refresh" :size="15" /></template>
          刷新
        </n-button>
      </div>
    </header>

    <n-alert v-if="errorMessage" type="error" :bordered="false">
      {{ errorMessage }}
      <template #action>
        <n-button size="small" secondary @click="loadOverview()">重试</n-button>
      </template>
    </n-alert>

    <!-- 面板不可用：把原因和下一步摊开，而不是给一片空白 -->
    <n-alert v-if="data && !available" type="warning" :bordered="false">
      <p class="monitor__hint">{{ data.hint }}</p>
      <p v-if="data.profileName" class="monitor__hint-sub">
        当前实例：{{ data.profileName }}
        <template v-if="panelUrl">· 面板 {{ panelUrl }}</template>
      </p>
      <template #action>
        <n-button v-if="isRemoteTarget" size="small" secondary @click="openRemotePanels(data.remoteId)">
          检查远程端
        </n-button>
        <n-button v-else-if="canEditConfig" size="small" secondary @click="editProfile">
          编辑这套配置
        </n-button>
        <template v-else>
          <n-button size="small" secondary @click="openRemotePanels()">添加远程端</n-button>
          <n-button size="small" quaternary @click="goServers">去服务端管理</n-button>
        </template>
      </template>
    </n-alert>

    <!-- 概况：统计卡 -->
    <section v-if="available" class="monitor__stats">
      <stat-card
        label="代理入口"
        :value="`${stats.onlineCount ?? 0}/${stats.proxyCount ?? 0}`"
        icon="proxy"
        tone="brand"
        :hint="`离线 ${stats.offlineCount ?? 0} 个`"
        :loading="loading"
      />
      <stat-card
        label="当前连接"
        :value="formatNumber(stats.curConns)"
        icon="link"
        tone="rose"
        hint="所有代理的连接数合计"
        :loading="loading"
      />
      <stat-card
        label="今日入站"
        :value="formatBytes(stats.todayTrafficIn)"
        icon="upload"
        tone="teal"
        hint="frps 侧当日累计"
        :loading="loading"
      />
      <stat-card
        label="今日出站"
        :value="formatBytes(stats.todayTrafficOut)"
        icon="activity"
        tone="sand"
        hint="frps 侧当日累计"
        :loading="loading"
      />
    </section>

    <section-card
      v-if="available"
      title="实时流量"
      :subtitle="updatedAt ? `更新于 ${updatedAt}${autoRefresh ? ' · 每 20 秒自动刷新' : ''}` : ''"
      icon="activity"
    >
      <template #extra>
        <span v-if="panelUrl" class="monitor__panel mono">{{ panelUrl }}</span>
      </template>

      <div v-if="serverChips.length" class="monitor__chips">
        <span v-for="chip in serverChips" :key="chip" class="monitor__chip">{{ chip }}</span>
      </div>

      <monitor-charts
        :stats="stats"
        :proxies="proxies"
        :trend="trend"
        :trend-name="selectedProxyName"
        :trend-loading="trendLoading"
      />
    </section-card>

    <section-card
      v-if="available"
      title="代理运行状态"
      subtitle="点任意一行查看该代理的日流量趋势"
      icon="proxy"
      flush
    >
      <proxy-stat-table
        :proxies="proxies"
        :selected-name="selectedProxyName"
        :loading="loading"
        @select="handleSelectProxy"
      />
    </section-card>

    <p class="monitor__foot">
      面板数据由 frps 自身统计，重启 frps 后当日流量会重新计数；长期历史请在 `configs/` 与 frps 日志里查。
    </p>

    <!-- 远程端管理：frps 跑在服务器 / docker 时用它的面板地址看监控 -->
    <remote-panel-modal
      v-model:show="remoteModalVisible"
      :edit-id="remoteEditId"
      @changed="handleRemoteChanged"
    />
  </div>
</template>

<style scoped>
.monitor {
  display: flex;
  flex-direction: column;
  gap: var(--sp-4);
}

.monitor__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--sp-3);
  flex-wrap: wrap;
}

.monitor__tools {
  display: flex;
  align-items: center;
  gap: var(--sp-3);
}

.monitor__select {
  min-width: 190px;
}

.monitor__auto {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: var(--fs-xs);
  color: var(--c-text-secondary);
  white-space: nowrap;
}

.monitor__stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--sp-4);
}

.monitor__panel {
  font-size: var(--fs-xs);
  color: var(--c-brand-700);
  background: var(--c-brand-050);
  border-radius: var(--r-xs);
  padding: 2px 8px;
}

.monitor__chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: var(--sp-3);
}

.monitor__chip {
  padding: 2px 8px;
  border-radius: var(--r-xs);
  background: var(--c-surface-soft);
  border: 1px solid var(--c-border);
  font-size: var(--fs-xs);
  color: var(--c-text-secondary);
}

.monitor__hint {
  margin: 0;
  font-size: var(--fs-sm);
}

.monitor__hint-sub {
  margin: 4px 0 0;
  font-size: var(--fs-xs);
  color: var(--c-text-secondary);
}

.monitor__foot {
  margin: 0;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

@media (max-width: 1100px) {
  .monitor__stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 640px) {
  .monitor__stats {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
