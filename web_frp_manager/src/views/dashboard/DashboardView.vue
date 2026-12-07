<script setup>
/**
 * 概览主页。
 * 1) 顶部问候横幅：账号、日期、各角色配置套数与运行情况；
 * 2) 四个统计卡：服务端/客户端配置、代理条目、运行中进程（多实例合计）；
 * 3) 配置运行网格：每套档案一张卡，直接点「运行/停止/配置/日志」，卡片上带 PID、时长与上次结果；
 * 4) 最近活动（运行记录）+ 快速开始引导；
 * 数据一次性来自 GET /api/dashboard/overview（含 runtime），刷新按钮重新拉取。
 *
 * —— 分区索引 ——
 * 状态与派生数据 —— 约 15-145 —— greeting / todayText / stats / runtime / programs / quickSteps
 * 数据加载与运行操作 —— 约 147-230 —— loadOverview / openRun / stopInstance / stopAll / openLog
 * 模板·问候横幅 —— 已拆到 components/DashboardHero.vue
 * 模板·统计卡与运行网格 —— 约 245-275 —— stat-grid / run-grid
 * 模板·活动+引导 —— 约 277-315 —— activity-card / steps
 * 模板·弹窗 —— 约 317-345 —— run-modal / log-modal / config-preview
 * 样式·横幅/卡片/步骤/响应式 —— 约 345-660
 */
import { computed, onMounted, ref } from "vue";
import { useRouter } from "vue-router";
import { useDialog } from "naive-ui";
import AppIcon from "@/components/common/AppIcon.vue";
import SectionCard from "@/components/common/SectionCard.vue";
import StatCard from "@/components/common/StatCard.vue";
import { DashboardApi, ProfileApi, RuntimeApi } from "@/util/ApiUtils";
import { currentDisplayName } from "@/util/authStore";
import { notifyError, notifySuccess, notifyWarning } from "@/util/notify";
import ActivityCard from "./components/ActivityCard.vue";
import DashboardHero from "./components/DashboardHero.vue";
import ProfilePreviewModal from "@/components/common/ProfilePreviewModal.vue";
import RunModal from "./components/RunModal.vue";
import RunGrid from "./components/RunGrid.vue";
import RuntimeLogModal from "@/components/common/RuntimeLogModal.vue";

const router = useRouter();
const dialog = useDialog();
const overview = ref(null);
const loading = ref(true);
const refreshing = ref(false);
const errorMessage = ref("");
const updatedAt = ref("");

const username = currentDisplayName;
const greeting = computed(() => {
  const hour = new Date().getHours();
  if (hour < 6) return "凌晨好";
  if (hour < 11) return "早上好";
  if (hour < 14) return "中午好";
  if (hour < 18) return "下午好";
  return "晚上好";
});

const todayText = computed(() =>
  new Date().toLocaleDateString("zh-CN", { year: "numeric", month: "long", day: "numeric", weekday: "long" })
);

const stats = computed(() => {
  const s = overview.value?.stats || {};
  return [
    {
      key: "server",
      label: "服务端配置",
      value: s.serverCount ?? 0,
      suffix: "套",
      icon: "server",
      tone: "brand",
      hint: roleCounts.value.frps.total
        ? `${roleCounts.value.frps.running} 个运行中`
        : "还没有配置",
    },
    {
      key: "client",
      label: "客户端配置",
      value: s.clientCount ?? 0,
      suffix: "套",
      icon: "client",
      tone: "rose",
      hint: roleCounts.value.frpc.total
        ? `${roleCounts.value.frpc.running} 个运行中`
        : "还没有配置",
    },
    {
      key: "proxy",
      label: "代理条目",
      value: s.proxyCount ?? 0,
      suffix: "条",
      icon: "proxy",
      tone: "teal",
      hint: "所有 frpc 配置的代理条目合计",
    },
    {
      key: "running",
      label: "运行中进程",
      value: s.runningCount ?? 0,
      suffix: "个",
      icon: "activity",
      tone: "sand",
      hint: "多套配置可并行运行",
    },
  ];
});


/**
 * 各角色的配置数与运行数（横幅 chips 与统计卡用）。
 * 没有「当前启用」概念后，横幅展示的是「有几套配置 / 几个在跑」。
 */
const roleCounts = computed(() => {
  const s = overview.value?.stats || {};
  return {
    frps: { total: Number(s.frpsProfileCount) || 0, running: Number(s.frpsRunning) || 0 },
    frpc: { total: Number(s.frpcProfileCount) || 0, running: Number(s.frpcRunning) || 0 },
  };
});

/** 环境速览两行：按角色显示是否在运行 */
const componentRows = computed(() => [
  { key: "frps", label: "服务端 frps", running: roleCounts.value.frps.running > 0 },
  { key: "frpc", label: "客户端 frpc", running: roleCounts.value.frpc.running > 0 },
]);

const quickSteps = [
  { title: "确认运行环境", desc: "读取已登记的程序与保存的配置", done: true },
  { title: "配置服务端", desc: "设置 frps 的 bindPort 与鉴权 token", route: "servers" },
  { title: "接入客户端", desc: "让 frpc 指向你的服务器地址", route: "clients" },
  { title: "添加代理", desc: "在客户端配置里添加 [[proxies]] 规则", route: "clients" },
];

/** 拉取概览数据；silent=true 时不显示骨架屏（用于手动刷新） */
async function loadOverview({ silent = false } = {}) {
  if (silent) {
    refreshing.value = true;
  } else {
    loading.value = true;
  }
  errorMessage.value = "";
  try {
    overview.value = await DashboardApi.overview({ silent: true });
    updatedAt.value = new Date().toLocaleTimeString("zh-CN", { hour12: false });
  } catch (error) {
    errorMessage.value = error?.message || "加载概览失败";
  } finally {
    loading.value = false;
    refreshing.value = false;
  }
}

onMounted(() => loadOverview());

/* ==================== 运行实例操作 ==================== */

/** 运行实例（来自 overview.runtime） */
const runtime = computed(() => overview.value?.runtime || null);
/** 配置运行网格的卡片（后端已把档案 + 运行态 + 上次结果算好） */
const runCards = computed(() => runtime.value?.cards || []);
/** 运行程序路径：网格顶部展示一行，不再单独占一张环境卡 */
const programs = computed(() =>
  [overview.value?.frps, overview.value?.frpc].filter(Boolean).map((comp) => ({
    role: comp.role,
    path: comp.exePath || "",
    exists: Boolean(comp.exeExists),
  }))
);
/** 最近活动：进程启停与退出记录 */
const recentRuns = computed(() => runtime.value?.recent || []);
/** 代理条目合计（所有 frpc 配置之和，来自后端统计） */
const proxyTotal = computed(() => Number(overview.value?.stats?.proxyCount) || 0);

const runVisible = ref(false);
const stoppingId = ref(0);
const startingId = ref(0);

// 配置内容预览
const configVisible = ref(false);
const configLoading = ref(false);
const configText = ref("");
const configPath = ref("");
// 预览弹窗当前对应的卡片，用于「编辑配置」跳转（需 profileId + role）
const configCard = ref(null);

// 日志弹窗
const logVisible = ref(false);
const logLoading = ref(false);
const logError = ref("");
const logContent = ref("");
const logTarget = ref(null);

/** 打开运行弹窗（选角色 → 多选档案 → 启动） */
function openRun() {
  runVisible.value = true;
}

/** 启动完成后刷新概览（新进程会出现在运行列表里） */
function handleStarted() {
  loadOverview({ silent: true });
}

/**
 * 停止单个实例：二次确认（停服务可能影响正在穿透的连接）。
 * 注意入参是运行网格的卡片（RunCardDTO）：实例 id 在 `instanceId`，名称在 `name`，
 * 不是运行记录（ProcessDTO）的 `id` / `profileName`——用错就会变成「缺少运行实例 id」。
 */
function confirmStop(card) {
  if (!card?.instanceId) {
    notifyWarning("这套配置没有正在运行的实例，可能已经退出，请刷新");
    loadOverview({ silent: true });
    return;
  }
  dialog.warning({
    title: "停止运行",
    content: `确定停止「${card.name}」（${card.role === "frps" ? "服务端" : "客户端"}，PID ${card.pid}）？`,
    positiveText: "停止",
    negativeText: "取消",
    onPositiveClick: () => stopInstance(card),
  });
}

/** 真正执行停止（入参：RunCardDTO） */
async function stopInstance(card) {
  stoppingId.value = card.instanceId;
  try {
    await RuntimeApi.stop({ instanceId: card.instanceId }, { silent: true });
    notifySuccess(`已停止：${card.name}`);
    await loadOverview({ silent: true });
  } catch (error) {
    notifyError(error?.message || "停止失败");
  } finally {
    stoppingId.value = 0;
  }
}

/** 一键停止全部 */
function confirmStopAll() {
  const count = runtime.value?.running?.length || 0;
  dialog.warning({
    title: "停止全部进程",
    content: `确定停止全部 ${count} 个运行中的进程？`,
    positiveText: "全部停止",
    negativeText: "取消",
    onPositiveClick: () => stopAll(),
  });
}

async function stopAll() {
  try {
    const result = await RuntimeApi.stopAll({ silent: true });
    notifySuccess(`已停止 ${result?.stopped ?? 0} 个进程`);
    await loadOverview({ silent: true });
  } catch (error) {
    notifyError(error?.message || "停止失败");
  }
}

/** 查看某个实例的日志尾巴 */
async function openLog(item) {
  logTarget.value = item;
  logContent.value = "";
  logError.value = "";
  logVisible.value = true;
  if (!item?.id) {
    logLoading.value = false;
    logError.value = "这次启动没有产生日志（参数校验就失败了）";
    return;
  }
  logLoading.value = true;
  try {
    const data = await RuntimeApi.log({ instanceId: item.id, lines: 300 }, { silent: true });
    logContent.value = data?.tail || "";
  } catch (error) {
    logError.value = error?.message || "读取日志失败";
  } finally {
    logLoading.value = false;
  }
}

/** 从「启动失败」直接打开该实例的完整日志（item 来自 StartResultDTO） */
function handleViewLog(item) {
  openLog({
    id: item.instanceId,
    profileName: item.profileName,
    logFile: item.logFile || "",
  });
}

/**
 * 网格卡片直接运行：不用先开弹窗选档案。
 * 成功 → 刷新；（启动后立即退出）→ 提示结论并直接弹出日志；参数错误 → 只提示原因。
 */
async function handleRunCard(card) {
  startingId.value = card.profileId;
  try {
    const result = await RuntimeApi.start({ profileId: card.profileId }, { silent: true });
    if (result?.started) {
      notifySuccess(`已启动：${result.profileName}（PID ${result.pid}）`);
    } else {
      notifyWarning(result?.message || "启动失败");
      openLog({
        id: result?.instanceId,
        profileName: result?.profileName || card.name,
        logFile: result?.logFile || card.logFile || "",
      });
    }
    await loadOverview({ silent: true });
  } catch (error) {
    notifyError(error?.message || "启动失败");
  } finally {
    startingId.value = 0;
  }
}

/** 最近活动里的「再运行」：把运行记录映射成卡片形状，复用同一套启动逻辑 */
function handleRerunItem(item) {
  handleRunCard({
    profileId: item.profileId,
    name: item.profileName,
    logFile: item.logFile || "",
  });
}

/** 卡片上的日志按钮：运行中用当前实例，否则用最近一次的实例 */
function handleCardLog(card) {
  openLog({
    id: card.running ? card.instanceId : card.lastInstanceId,
    profileName: card.name,
    logFile: card.logFile || "",
  });
}

/**
 * 卡片上的「配置」：直接看这套档案当前生效的配置内容。
 * 后端 /profiles/{id}/preview 对两种来源都返回文本（本地文件读原文，表单配置读库里的 JSON），
 * 因此概览页不需要知道档案是哪种来源。
 */
async function handleCardConfig(card) {
  configCard.value = card;
  configPath.value = card.configPath || "";
  configText.value = "";
  configVisible.value = true;
  configLoading.value = true;
  try {
    const result = await ProfileApi.preview(card.profileId, { silent: true });
    configText.value = result?.content || "（配置为空）";
    configPath.value = result?.configPath || configPath.value;
  } catch (error) {
    configText.value = `读取失败：${error?.message || "未知错误"}`;
  } finally {
    configLoading.value = false;
  }
}

/**
 * 预览弹窗里的「编辑配置」：关掉预览，跳到对应角色管理页并带上 `?edit=<profileId>`。
 * 档案页的 openFromQuery 会自动打开该档案的编辑弹窗（frps → 服务端管理，frpc → 客户端管理）。
 */
function handleConfigEdit() {
  const card = configCard.value;
  configVisible.value = false;
  if (!card) {
    return;
  }
  router.push({
    name: card.role === "frps" ? "servers" : "clients",
    query: { edit: card.profileId },
  });
}
</script>

<template>
  <div class="dashboard">
    <dashboard-hero
      :greeting="greeting"
      :username="username"
      :today-text="todayText"
      :role-counts="roleCounts"
      :component-rows="componentRows"
      :proxy-count="proxyTotal"
    />

    <!-- ==================== 统计卡 ==================== -->
    <section class="stat-grid">
      <stat-card
        v-for="item in stats"
        :key="item.key"
        :label="item.label"
        :value="item.value"
        :suffix="item.suffix"
        :icon="item.icon"
        :tone="item.tone"
        :hint="item.hint"
        :loading="loading"
      />
    </section>

    <!-- ==================== 配置运行网格（每张卡直接运行/停止） ==================== -->
    <run-grid
      :cards="runCards"
      :loading="loading || refreshing"
      :starting-id="startingId"
      :stopping-id="stoppingId"
      :programs="programs"
      @run="handleRunCard"
      @stop="confirmStop"
      @log="handleCardLog"
      @config="handleCardConfig"
      @stop-all="confirmStopAll"
      @manage="openRun"
      @settings="router.push({ name: 'settings' })"
      @refresh="loadOverview({ silent: true })"
    />

    <n-alert v-if="errorMessage" type="error" :bordered="false" class="dashboard__alert">
      {{ errorMessage }}
      <template #action>
        <n-button size="small" secondary @click="loadOverview({ silent: true })">重试</n-button>
      </template>
    </n-alert>

    <!-- ==================== 最近活动 + 快速开始 ==================== -->
    <section class="content-grid">
      <activity-card
        :recent="recentRuns"
        :loading="loading || refreshing"
        @log="openLog"
        @rerun="handleRerunItem"
        @refresh="loadOverview({ silent: true })"
      />

      <section-card title="快速开始" subtitle="把一条隧道跑起来只要四步" icon="sparkle">
        <ol class="steps">
          <li v-for="(step, index) in quickSteps" :key="step.title" class="steps__item">
            <span class="steps__index" :class="{ 'is-done': step.done }">
              <app-icon v-if="step.done" name="check" :size="14" />
              <template v-else>{{ index + 1 }}</template>
            </span>
            <div class="steps__body">
              <p class="steps__title">{{ step.title }}</p>
              <p class="steps__desc">{{ step.desc }}</p>
            </div>
            <button v-if="step.route" class="steps__go" @click="router.push({ name: step.route })">
              <app-icon name="arrowRight" :size="15" />
            </button>
          </li>
        </ol>

        <div class="steps__tip">
          <app-icon name="info" :size="15" />
          <span>所有配置改动都会先校验再落盘，避免写坏配置导致 frpc 起不来。</span>
        </div>
      </section-card>
    </section>

    <p class="dashboard__foot">
      数据更新时间 {{ updatedAt || "—" }} · 配置文件读取自本机 frp 运行目录
    </p>

    <!-- ==================== 弹窗 ==================== -->
    <run-modal v-model:show="runVisible" @started="handleStarted" @view-log="handleViewLog" />
    <profile-preview-modal
      v-model:show="configVisible"
      :path="configPath"
      :text="configText"
      :loading="configLoading"
      editable
      @edit="handleConfigEdit"
    />
    <runtime-log-modal
      v-model:show="logVisible"
      :title="logTarget ? `${logTarget.profileName} 运行日志` : '运行日志'"
      :log-file="logTarget?.logFile || ''"
      :content="logContent"
      :loading="logLoading"
      :error-message="logError"
    />
  </div>
</template>

<style scoped>
.dashboard {
  display: flex;
  flex-direction: column;
  gap: var(--sp-5);
}

/* ==================== 统计卡栅格 ==================== */
.stat-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--sp-4);
}

.dashboard__alert {
  border-radius: var(--r-md);
}

/* ==================== 环境 + 快速开始 ==================== */
.content-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.35fr) minmax(0, 1fr);
  gap: var(--sp-5);
  align-items: start;
}

.steps {
  display: flex;
  flex-direction: column;
  gap: var(--sp-1);
}

.steps__item {
  display: flex;
  align-items: flex-start;
  gap: var(--sp-3);
  padding: 9px var(--sp-2);
  border-radius: var(--r-sm);
  transition: background 0.18s ease;
}

.steps__item:hover {
  background: var(--c-surface-soft);
}

.steps__index {
  display: grid;
  place-items: center;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: var(--c-brand-100);
  color: var(--c-brand-700);
  font-size: var(--fs-xs);
  font-weight: 700;
  flex: 0 0 auto;
  margin-top: 1px;
}

.steps__index.is-done {
  background: var(--c-success-bg);
  color: var(--c-success);
}

.steps__body {
  min-width: 0;
  flex: 1 1 auto;
}

.steps__title {
  font-size: var(--fs-base);
  font-weight: 600;
  color: var(--c-ink-900);
}

.steps__desc {
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

.steps__go {
  display: grid;
  place-items: center;
  width: 26px;
  height: 26px;
  border: 1px solid var(--c-border);
  border-radius: var(--r-sm);
  background: var(--c-surface);
  color: var(--c-text-muted);
  cursor: pointer;
  transition: all 0.18s ease;
}

.steps__go:hover {
  border-color: var(--c-brand-300);
  background: var(--c-brand-050);
  color: var(--c-brand-700);
}

.steps__tip {
  display: flex;
  gap: var(--sp-2);
  margin-top: var(--sp-4);
  padding: var(--sp-3);
  border-radius: var(--r-md);
  background: var(--c-rose-050);
  border: 1px solid var(--c-rose-100);
  font-size: var(--fs-xs);
  line-height: 1.6;
  color: var(--c-rose-600);
}

.dashboard__foot {
  padding-bottom: var(--sp-2);
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
  text-align: center;
}

/* ==================== 响应式 ==================== */
@media (max-width: 1180px) {
  .stat-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 960px) {
  .content-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 560px) {
  .stat-grid {
    grid-template-columns: minmax(0, 1fr);
  }

}
</style>
