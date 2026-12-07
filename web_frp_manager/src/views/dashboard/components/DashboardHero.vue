<script setup>
/**
 * 概览页顶部问候横幅：问候语、日期、各角色配置套数与运行情况。
 * 纯展示组件——数据由 DashboardView 传入，自身不发请求。
 *
 * —— 分区索引 ——
 * 入参与推导 —— 约 10-28 —— props / hasRows
 * 模板       —— 约 30-95 —— 问候区 / 状态 chips / 环境速览面板
 * 样式       —— 约 96-300 —— hero 布局、装饰光斑、面板与响应式
 */
import { computed } from "vue";
import AppIcon from "@/components/common/AppIcon.vue";

const props = defineProps({
  greeting: { type: String, default: "你好" },
  username: { type: String, default: "" },
  todayText: { type: String, default: "" },
  /** 各角色统计：{ frps: { total, running }, frpc: { total, running } } */
  roleCounts: {
    type: Object,
    default: () => ({
      frps: { total: 0, running: 0 },
      frpc: { total: 0, running: 0 },
    }),
  },
  /** 环境速览行：[{ key, label, running }] */
  componentRows: { type: Array, default: () => [] },
  proxyCount: { type: Number, default: 0 },
});

/** 速览面板是否有数据（没有就不渲染右侧空壳） */
const hasRows = computed(() => props.componentRows.length > 0);
</script>

<template>
  <section class="hero">
    <div class="hero__deco hero__deco--rose" />
    <div class="hero__deco hero__deco--blue" />
    <div class="hero__grid" />

    <div class="hero__content">
      <p class="hero__eyebrow">
        <span class="hero__dot" />
        {{ todayText }}
      </p>
      <h1 class="hero__title">{{ greeting }}，{{ username }}</h1>
      <p class="hero__desc">
        在这里管理 FRP 的服务端与客户端：程序路径统一在「系统设置」中登记，
        多套配置可以同时运行，运行状态与代理入口在下方查看。
      </p>

      <div class="hero__chips">
        <span class="chip">
          <app-icon name="shield" :size="14" />
          数据存本机 SQLite
        </span>
        <span class="chip" :class="{ 'chip--muted': !roleCounts.frps?.total }">
          <app-icon name="server" :size="14" />
          服务端 · {{ roleCounts.frps?.total || 0 }} 套配置
          <template v-if="roleCounts.frps?.running">（{{ roleCounts.frps.running }} 个运行中）</template>
        </span>
        <span class="chip" :class="{ 'chip--muted': !roleCounts.frpc?.total }">
          <app-icon name="client" :size="14" />
          客户端 · {{ roleCounts.frpc?.total || 0 }} 套配置
          <template v-if="roleCounts.frpc?.running">（{{ roleCounts.frpc.running }} 个运行中）</template>
        </span>
      </div>
    </div>

    <div v-if="hasRows" class="hero__panel">
      <p class="hero__panel-title">环境速览</p>
      <div v-for="row in componentRows" :key="row.key" class="hero__panel-row">
        <span class="hero__panel-dot" :class="{ 'is-on': row.running }" />
        <span class="hero__panel-label">{{ row.label }}</span>
        <span class="hero__panel-state">{{ row.running ? "运行中" : "已停止" }}</span>
      </div>
      <div class="hero__panel-divider" />
      <div class="hero__panel-foot">
        <span>代理条目</span>
        <strong>{{ proxyCount }}</strong>
      </div>
    </div>
  </section>
</template>

<style scoped>
.hero {
  position: relative;
  display: flex;
  gap: var(--sp-6);
  align-items: stretch;
  padding: var(--sp-8);
  border-radius: var(--r-xl);
  background: var(--g-hero);
  color: var(--c-text-inverse);
  box-shadow: var(--shadow-brand);
  overflow: hidden;
  isolation: isolate;
}

.hero__deco {
  position: absolute;
  border-radius: 50%;
  filter: blur(52px);
  z-index: -1;
}

.hero__deco--rose {
  width: 320px;
  height: 320px;
  right: 8%;
  top: -160px;
  background: radial-gradient(circle, rgba(226, 174, 185, 0.7) 0%, rgba(226, 174, 185, 0) 70%);
}

.hero__deco--blue {
  width: 380px;
  height: 380px;
  left: -120px;
  bottom: -220px;
  background: radial-gradient(circle, rgba(95, 152, 176, 0.85) 0%, rgba(95, 152, 176, 0) 70%);
}

.hero__grid {
  position: absolute;
  inset: 0;
  z-index: -1;
  background-image: linear-gradient(rgba(255, 255, 255, 0.05) 1px, transparent 1px),
    linear-gradient(90deg, rgba(255, 255, 255, 0.05) 1px, transparent 1px);
  background-size: 40px 40px;
  mask-image: radial-gradient(circle at 20% 20%, rgba(0, 0, 0, 0.85), transparent 72%);
}

.hero__content {
  flex: 1 1 auto;
  min-width: 0;
}

.hero__eyebrow {
  display: inline-flex;
  align-items: center;
  gap: var(--sp-2);
  padding: 4px 10px;
  border-radius: var(--r-pill);
  background: rgba(255, 255, 255, 0.12);
  border: 1px solid rgba(255, 255, 255, 0.14);
  font-size: var(--fs-xs);
  letter-spacing: 0.02em;
  color: rgba(238, 243, 245, 0.9);
}

.hero__dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--c-rose-300);
  box-shadow: 0 0 0 3px rgba(226, 174, 185, 0.28);
}

.hero__title {
  margin-top: var(--sp-4);
  font-size: clamp(24px, 2.4vw, 32px);
  font-weight: 700;
  letter-spacing: -0.02em;
  line-height: 1.28;
}

.hero__desc {
  max-width: 56ch;
  margin-top: var(--sp-3);
  font-size: var(--fs-base);
  line-height: 1.7;
  color: rgba(215, 228, 234, 0.92);
}

.hero__desc strong {
  color: #ffffff;
  font-weight: 600;
}

.hero__chips {
  display: flex;
  flex-wrap: wrap;
  gap: var(--sp-2);
  margin-top: var(--sp-5);
}

.chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 5px 11px;
  border-radius: var(--r-pill);
  background: rgba(255, 255, 255, 0.1);
  border: 1px solid rgba(255, 255, 255, 0.12);
  font-size: var(--fs-xs);
  color: rgba(238, 243, 245, 0.92);
}

/* 未选择配置时降低存在感，避免看起来像已生效的档案名 */
.chip--muted {
  background: rgba(255, 255, 255, 0.04);
  border-style: dashed;
  border-color: rgba(255, 255, 255, 0.24);
  color: rgba(215, 228, 234, 0.72);
}

/* 环境速览面板 */
.hero__panel {
  flex: 0 0 232px;
  align-self: flex-start;
  padding: var(--sp-4);
  border-radius: var(--r-lg);
  background: rgba(255, 255, 255, 0.1);
  border: 1px solid rgba(255, 255, 255, 0.16);
  backdrop-filter: blur(6px);
}

.hero__panel-title {
  font-size: var(--fs-xs);
  letter-spacing: 0.12em;
  text-transform: uppercase;
  color: rgba(215, 228, 234, 0.75);
}

.hero__panel-row {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
  margin-top: var(--sp-3);
  font-size: var(--fs-sm);
}

.hero__panel-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.42);
}

.hero__panel-dot.is-on {
  background: #8fe0c4;
  box-shadow: 0 0 0 3px rgba(143, 224, 196, 0.22);
}

.hero__panel-label {
  font-family: var(--font-mono);
  color: rgba(238, 243, 245, 0.95);
}

.hero__panel-state {
  margin-left: auto;
  font-size: var(--fs-xs);
  color: rgba(215, 228, 234, 0.72);
}

.hero__panel-divider {
  height: 1px;
  margin: var(--sp-3) 0;
  background: rgba(255, 255, 255, 0.16);
}

.hero__panel-foot {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  font-size: var(--fs-xs);
  color: rgba(215, 228, 234, 0.8);
}

.hero__panel-foot strong {
  font-size: var(--fs-xl);
  font-weight: 680;
  color: #ffffff;
  font-variant-numeric: tabular-nums;
}

@media (max-width: 960px) {
  .hero {
    padding: var(--sp-6);
  }

  .hero__panel {
    display: none;
  }
}

@media (max-width: 560px) {
  .hero {
    padding: var(--sp-5);
    border-radius: var(--r-lg);
  }

  .hero__desc {
    font-size: var(--fs-sm);
  }
}
</style>
