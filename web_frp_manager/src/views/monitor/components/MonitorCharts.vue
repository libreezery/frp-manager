<script setup>
/**
 * 运行监控的三张图：代理类型分布（饼）、今日流量 Top（堆叠柱）、选中代理的日流量趋势（折线）。
 *
 * 只做展示：数据由父页面通过 /api/monitor/* 取回后传入，这里不发请求。
 * 配色从 theme.css 的 token 运行时读取——canvas 里用不了 CSS 变量，
 * 但也不写死色值，换主题时图表跟着变。
 */
import { computed } from "vue";
import EChart from "@/components/common/EChart.vue";
import { formatBytes } from "@/util/format";

const props = defineProps({
  /** 后端统计（含 byType 类型分布） */
  stats: { type: Object, default: () => ({}) },
  /** 代理运行状态列表 */
  proxies: { type: Array, default: () => [] },
  /** 选中代理的日流量趋势（未选中为 null） */
  trend: { type: Object, default: null },
  trendName: { type: String, default: "" },
  trendLoading: { type: Boolean, default: false },
});

/** 读一个设计 token（读不到就用兜底色，保证图表永远能画出来） */
function token(name, fallback) {
  const value = getComputedStyle(document.documentElement).getPropertyValue(name);
  return value && value.trim() ? value.trim() : fallback;
}

/** 图表色板：品牌蓝 + 玫瑰粉交替，取自 theme.css */
function palette() {
  return [
    token("--c-brand-500", "#498098"),
    token("--c-rose-500", "#c77f8f"),
    token("--c-brand-600", "#3f6b83"),
    token("--c-rose-300", "#e2aeb9"),
    token("--c-brand-400", "#5f98b0"),
    token("--c-success", "#4f9a8c"),
    token("--c-brand-700", "#2e5265"),
    token("--c-warning", "#c9a978"),
  ];
}

const axisColor = () => token("--c-text-muted", "#8a98a6");
const dividerColor = () => token("--c-divider", "#eef1f4");

/** 代理类型中文/大写展示名 */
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

/** 饼图：各类型代理数量 */
const typeOption = computed(() => {
  const byType = props.stats?.byType || {};
  const data = Object.entries(byType).map(([type, count]) => ({
    name: TYPE_LABELS[type] || type.toUpperCase(),
    value: count,
  }));
  return {
    color: palette(),
    tooltip: { trigger: "item", formatter: "{b}：{c} 个（{d}%）" },
    legend: {
      bottom: 0,
      icon: "circle",
      itemWidth: 8,
      itemHeight: 8,
      textStyle: { color: axisColor(), fontSize: 11 },
    },
    series: [
      {
        type: "pie",
        radius: ["44%", "70%"],
        center: ["50%", "44%"],
        avoidLabelOverlap: true,
        itemStyle: { borderColor: "#fff", borderWidth: 2 },
        label: { show: false },
        emphasis: { label: { show: false } },
        data,
      },
    ],
  };
});

/** 柱状图：今日流量 Top 8（入/出堆叠） */
const trafficTopOption = computed(() => {
  const top = [...props.proxies]
    .sort(
      (a, b) =>
        b.todayTrafficIn + b.todayTrafficOut - (a.todayTrafficIn + a.todayTrafficOut)
    )
    .slice(0, 8);
  const colors = palette();
  return {
    color: [colors[0], colors[1]],
    tooltip: {
      trigger: "axis",
      axisPointer: { type: "shadow" },
      valueFormatter: (value) => formatBytes(value),
    },
    legend: {
      top: 0,
      right: 0,
      icon: "circle",
      itemWidth: 8,
      itemHeight: 8,
      textStyle: { color: axisColor(), fontSize: 11 },
    },
    grid: { left: 4, right: 8, top: 30, bottom: 0, containLabel: true },
    xAxis: {
      type: "category",
      data: top.map((item) => item.name),
      axisLabel: { color: axisColor(), fontSize: 11, interval: 0, width: 68, overflow: "truncate" },
      axisLine: { lineStyle: { color: dividerColor() } },
      axisTick: { show: false },
    },
    yAxis: {
      type: "value",
      axisLabel: { color: axisColor(), fontSize: 11, formatter: (value) => formatBytes(value) },
      splitLine: { lineStyle: { color: dividerColor() } },
    },
    series: [
      {
        name: "入站",
        type: "bar",
        stack: "traffic",
        barMaxWidth: 22,
        data: top.map((item) => item.todayTrafficIn),
      },
      {
        name: "出站",
        type: "bar",
        stack: "traffic",
        barMaxWidth: 22,
        data: top.map((item) => item.todayTrafficOut),
      },
    ],
  };
});

/** 折线图：选中代理按天的入/出流量（面板只保留最近若干天） */
const trendOption = computed(() => {
  const trend = props.trend;
  const colors = palette();
  return {
    color: [colors[0], colors[1]],
    tooltip: {
      trigger: "axis",
      valueFormatter: (value) => formatBytes(value),
    },
    legend: {
      top: 0,
      right: 0,
      icon: "circle",
      itemWidth: 8,
      itemHeight: 8,
      textStyle: { color: axisColor(), fontSize: 11 },
    },
    grid: { left: 4, right: 8, top: 30, bottom: 0, containLabel: true },
    xAxis: {
      type: "category",
      boundaryGap: false,
      data: trend?.labels || [],
      axisLabel: { color: axisColor(), fontSize: 11 },
      axisLine: { lineStyle: { color: dividerColor() } },
      axisTick: { show: false },
    },
    yAxis: {
      type: "value",
      axisLabel: { color: axisColor(), fontSize: 11, formatter: (value) => formatBytes(value) },
      splitLine: { lineStyle: { color: dividerColor() } },
    },
    series: [
      {
        name: "入站",
        type: "line",
        smooth: true,
        showSymbol: false,
        areaStyle: { opacity: 0.14 },
        data: trend?.trafficIn || [],
      },
      {
        name: "出站",
        type: "line",
        smooth: true,
        showSymbol: false,
        areaStyle: { opacity: 0.14 },
        data: trend?.trafficOut || [],
      },
    ],
  };
});
</script>

<template>
  <div class="monitor-charts">
    <section class="monitor-charts__card">
      <h3>代理类型分布</h3>
      <e-chart v-if="proxies.length" :option="typeOption" height="248px" />
      <p v-else class="monitor-charts__empty">暂无代理</p>
    </section>

    <section class="monitor-charts__card">
      <h3>今日流量 Top 8</h3>
      <e-chart v-if="proxies.length" :option="trafficTopOption" height="248px" />
      <p v-else class="monitor-charts__empty">暂无流量数据</p>
    </section>

    <section class="monitor-charts__card monitor-charts__card--wide">
      <h3>
        日流量趋势
        <span v-if="trendName" class="monitor-charts__tag">{{ trendName }}</span>
      </h3>
      <n-spin :show="trendLoading">
        <e-chart v-if="trend && trend.labels?.length" :option="trendOption" height="248px" />
        <p v-else class="monitor-charts__empty">
          {{ trendName ? "该代理还没有按天的流量记录（面板侧需运行一段时间）" : "点下方代理表格的「趋势」查看单个代理的日流量" }}
        </p>
      </n-spin>
    </section>
  </div>
</template>

<style scoped>
.monitor-charts {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--sp-4);
}

.monitor-charts__card {
  padding: var(--sp-4) var(--sp-4) var(--sp-2);
  border-radius: var(--r-md);
  background: var(--c-surface);
  border: 1px solid var(--c-border);
}

.monitor-charts__card--wide {
  grid-column: 1 / -1;
}

.monitor-charts__card h3 {
  margin: 0 0 var(--sp-2);
  font-size: var(--fs-sm);
  font-weight: 600;
  color: var(--c-text);
  display: flex;
  align-items: center;
  gap: var(--sp-2);
}

.monitor-charts__tag {
  padding: 1px 8px;
  border-radius: var(--r-xs);
  background: var(--c-brand-050);
  color: var(--c-brand-700);
  font-size: var(--fs-xs);
  font-weight: 500;
}

.monitor-charts__empty {
  margin: 0;
  padding: var(--sp-6) 0;
  text-align: center;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

@media (max-width: 900px) {
  .monitor-charts {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
