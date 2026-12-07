<script setup>
/**
 * 通用 ECharts 容器。
 *
 * 为什么单独封装：
 * 1) echarts 是按需打包的（只引入本项目用到的图型与组件），初始化逻辑不该散在各页面；
 * 2) 页面只关心 option，resize / 销毁 / 重复 setOption 的坑由这里统一处理；
 * 3) 组件卸载时必须 dispose，否则切换页面会残留 canvas 与监听（内存泄漏）。
 */
import { onBeforeUnmount, onMounted, ref, watch } from "vue";
import * as echarts from "echarts/core";
import { BarChart, LineChart, PieChart } from "echarts/charts";
import { GridComponent, LegendComponent, TooltipComponent } from "echarts/components";
import { CanvasRenderer } from "echarts/renderers";

echarts.use([
  BarChart,
  LineChart,
  PieChart,
  GridComponent,
  LegendComponent,
  TooltipComponent,
  CanvasRenderer,
]);

const props = defineProps({
  /** ECharts option（整体替换，不做合并） */
  option: { type: Object, required: true },
  /** 容器高度（CSS 值） */
  height: { type: String, default: "260px" },
});

const el = ref(null);
let chart = null;
let observer = null;

/** 创建实例并按当前 option 渲染 */
function create() {
  if (!el.value) {
    return;
  }
  chart = echarts.init(el.value);
  chart.setOption(props.option, true);
  // 容器宽度随布局变化（侧栏收起、窗口缩放），用 ResizeObserver 比监听 window.resize 准
  observer = new ResizeObserver(() => chart?.resize());
  observer.observe(el.value);
}

onMounted(create);

watch(
  () => props.option,
  (option) => chart?.setOption(option, true),
  { deep: true }
);

onBeforeUnmount(() => {
  observer?.disconnect();
  observer = null;
  chart?.dispose();
  chart = null;
});
</script>

<template>
  <div ref="el" class="echart" :style="{ height }"></div>
</template>

<style scoped>
.echart {
  width: 100%;
}
</style>
