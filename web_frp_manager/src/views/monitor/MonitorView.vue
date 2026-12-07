<script setup>
/**
 * 运行监控页：读 frps 内置面板（webServer）的实时数据并画图。
 *
 * 为什么不做采样/存库：面板本身提供今日流量与当前连接数，/api/traffic/{name} 还有按天流量，
 * 已经够回答「谁在跑、跑了多少」；自建时序表要额外维护定时任务与清理策略，收益不成比例。
 *
 * 页面职责：
 * 1) 顶栏：运行实例切换、自动刷新开关、手动刷新；
 * 2) 不可用时把原因摊开（未运行 / 未开 webServer / 密码不对 / 连不上），并给「编辑配置」入口；
 * 3) 可用时：统计卡 + 三张图（类型分布、今日流量 Top、单代理日流量趋势）+ 代理状态表。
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

const router = useRouter();

/** 自动刷新间隔（毫秒）：面板数据本身秒级更新，20 秒足够，也不至于打太频繁 */
const REFRESH_INTERVAL = 20000;

const loading = ref(true);
const refreshing = ref(false);
const errorMessage = ref("");
const data = ref(null);
/** 当前查看的 frps 实例（档案 id） */
const selectedProfileId = ref(null);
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

/** 实例下拉选项：多套 frps 并行时用来切换 */
const instanceOptions = computed(() =>
  instances.value.map((item) => ({
    label: item.pid ? `${item.profileName}（PID ${item.pid}）` : item.profileName,
    value: item.profileId,
  }))
);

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

/** 不可用时的下一步：面板没开/连不上→去改这套配置；连 frps 都没跑→去服务端管理 */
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
    const result = await MonitorApi.overview(
      { profileId: selectedProfileId.value },
      { silent: true }
    );
    data.value = result;
    selectedProfileId.value = result?.profileId ?? selectedProfileId.value;
    updatedAt.value = new Date().toLocaleTimeString("zh-CN", { hour12: false });
    syncTrendSelection(result?.proxies || []);
  } catch (error) {
    errorMessage.value = error?.message || "加载监控数据失败";
  }
  loading.value = false;
  refreshing.value = false;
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
    trend.value = await MonitorApi.traffic({ name }, { silent: true });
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

/** 切换实例：重新拉该实例的面板数据 */
function handleSwitchInstance(profileId) {
  selectedProfileId.value = profileId;
  loadOverview();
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
          数据来自 frps 内置面板（webServer），含代理在线状态、连接数与今日流量。
        </p>
      </div>
      <div class="monitor__tools">
        <n-select
          v-if="instanceOptions.length > 1"
          :value="selectedProfileId"
          :options="instanceOptions"
          size="small"
          class="monitor__select"
          @update:value="handleSwitchInstance"
        />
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
        <n-button v-if="canEditConfig" size="small" secondary @click="editProfile">
          编辑这套配置
        </n-button>
        <n-button v-else size="small" secondary @click="goServers">去服务端管理</n-button>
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
