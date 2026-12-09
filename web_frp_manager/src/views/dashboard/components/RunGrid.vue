<script setup>
/**
 * 概览页「配置运行」网格：每套配置档案一张卡，直接点卡上的按钮就能起停。
 *
 * 为什么用网格而不是列表：
 * 1) 用户的目标是「要把哪套跑起来」，卡片把「运行/停止」摆在明面上，少一层"先勾选再启动"；
 * 2) 卡片能同时表达三种信息：在不在跑（绿点 + PID + 时长）、能不能跑（置灰 + 原因）、上次结果（失败原因）；
 * 3) 多套配置时网格比列表更容易扫，宽度自适应（auto-fill 260px）。
 *
 * 顶部保留一行「运行程序」：frps/frpc 的可执行文件路径（未配置时高亮并给「系统设置」入口）——
 * 这样运行所需的两类信息（程序 + 配置）都在同一张卡里，不必再单独占一张「FRP 环境」卡。
 * 数据来自后端 runtime.cards（已把档案 + 运行态 + 上次结果算好），本组件只负责展示与事件上报。
 * 每张卡还能「配置」：直接看这套档案当前生效的配置内容（本地文件原文 / 表单配置的 JSON），
 * 不用跳回服务端/客户端管理页去翻。
 */
import { computed, ref } from "vue";
import AppIcon from "@/components/common/AppIcon.vue";
import SectionCard from "@/components/common/SectionCard.vue";

const props = defineProps({
  /** runtime.cards */
  cards: { type: Array, default: () => [] },
  loading: { type: Boolean, default: false },
  /** 正在启动的档案 id（按钮 loading） */
  startingId: { type: Number, default: 0 },
  /** 正在停止的实例 id */
  stoppingId: { type: Number, default: 0 },
  /** 运行程序信息：[{ role, path, exists }]，用于顶部一行展示程序路径 */
  programs: { type: Array, default: () => [] },
});

const emit = defineEmits(["run", "stop", "stop-all", "log", "config", "refresh", "manage", "settings"]);

const filter = ref("all");

const filtered = computed(() =>
  props.cards.filter((card) => filter.value === "all" || card.role === filter.value)
);
const runningCount = computed(() => props.cards.filter((card) => card.running).length);
const subtitle = computed(() =>
  props.cards.length
    ? `共 ${props.cards.length} 套配置 · 运行中 ${runningCount.value} 个`
    : "一个档案一个进程，可以同时跑多套"
);

/** 角色中文名 */
function roleLabel(role) {
  return role === "frps" ? "服务端" : "客户端";
}

/** 卡片上要展示的「上次结果」一行（运行中则不展示） */
function lastSummary(card) {
  if (!card.lastStatus) {
    return "";
  }
  const time = card.lastStartedAt ? ` · ${card.lastStartedAt.slice(11, 16)}` : "";
  return `上次：${card.lastStatusLabel}${time}${card.lastMessage ? " — " + card.lastMessage : ""}`;
}
</script>

<template>
  <section-card title="配置运行" :subtitle="subtitle" icon="power">
    <template #extra>
      <div class="run-grid__actions">
        <n-radio-group v-model:value="filter" size="small">
          <n-radio-button value="all">全部</n-radio-button>
          <n-radio-button value="frps">服务端</n-radio-button>
          <n-radio-button value="frpc">客户端</n-radio-button>
        </n-radio-group>
        <n-button
          v-if="runningCount"
          size="small"
          quaternary
          type="error"
          @click="emit('stop-all')"
        >
          全部停止
        </n-button>
        <n-button size="small" quaternary :loading="loading" @click="emit('refresh')">
          <template #icon><app-icon name="refresh" :size="15" /></template>
          刷新
        </n-button>
        <n-button size="small" secondary @click="emit('manage')">
          <template #icon><app-icon name="sparkle" :size="15" /></template>
          批量运行
        </n-button>
      </div>
    </template>

    <!-- 运行程序：只保留路径这一条关键信息 -->
    <div class="run-programs">
      <span class="run-programs__label">
        <app-icon name="terminal" :size="13" />运行程序
      </span>
      <span
        v-for="item in programs"
        :key="item.role"
        class="run-programs__item"
        :class="{ 'is-missing': !item.exists }"
      >
        <b>{{ item.role }}</b>
        <span class="mono run-programs__path" :title="item.path || '未配置'">
          {{ item.path || "未配置" }}
        </span>
      </span>
      <n-button size="tiny" quaternary @click="emit('settings')">系统设置</n-button>
    </div>

    <n-skeleton v-if="loading && !cards.length" :repeat="3" text />

    <div v-else-if="!cards.length" class="run-grid__empty">
      <app-icon name="info" :size="15" />
      还没有配置档案，先到「服务端 / 客户端管理」新增一套。
    </div>

    <div v-else class="run-grid">
      <article
        v-for="card in filtered"
        :key="card.profileId"
        class="run-card"
        :class="{ 'is-running': card.running, 'is-blocked': !card.running && !card.runnable }"
      >
        <!-- 头部：角色 + 名称 -->
        <header class="run-card__head">
          <n-tag size="tiny" round :bordered="false" :type="card.role === 'frps' ? 'info' : 'warning'">
            {{ roleLabel(card.role) }}
          </n-tag>
          <n-tag v-if="card.autoStart" size="tiny" round :bordered="false" type="success">自启</n-tag>
          <span class="run-card__name" :title="card.name">{{ card.name }}</span>
        </header>

        <!-- 状态行：运行中 / 上次结果 / 不可运行原因 -->
        <div v-if="card.running" class="run-card__status is-live">
          <span class="run-card__dot is-alive" />
          运行中 · PID {{ card.pid }} · {{ card.uptime }}
          <template v-if="card.role === 'frpc' && card.proxyCount"> · {{ card.proxyCount }} 个代理</template>
        </div>
        <div v-else-if="card.hint" class="run-card__status is-blocked">
          <app-icon name="warning" :size="13" />{{ card.hint }}
        </div>
        <div v-else-if="card.lastStatus" class="run-card__status" :class="`is-${card.lastStatus.toLowerCase()}`">
          <app-icon :name="card.lastStatus === 'FAILED' ? 'warning' : 'info'" :size="13" />
          <span class="run-card__last" :title="lastSummary(card)">{{ lastSummary(card) }}</span>
        </div>
        <div v-else class="run-card__status">
          <app-icon name="info" :size="13" />未运行
          <template v-if="card.role === 'frpc' && card.proxyCount"> · {{ card.proxyCount }} 个代理</template>
        </div>

        <!-- 操作：运行 / 停止 + 日志 -->
        <footer class="run-card__ops">
          <n-button
            v-if="card.running"
            size="small"
            secondary
            type="error"
            :loading="stoppingId === card.instanceId"
            @click="emit('stop', card)"
          >
            停止
          </n-button>
          <n-button
            v-else
            size="small"
            type="primary"
            strong
            :disabled="!card.runnable"
            :loading="startingId === card.profileId"
            @click="emit('run', card)"
          >
            <template #icon><app-icon name="power" :size="14" /></template>
            运行
          </n-button>
          <n-button
            size="small"
            quaternary
            :disabled="!card.configExists"
            @click="emit('config', card)"
          >
            配置
          </n-button>
          <n-button
            size="small"
            quaternary
            :disabled="!card.hasLog"
            @click="emit('log', card)"
          >
            日志
          </n-button>
        </footer>
      </article>
    </div>
  </section-card>
</template>

<style scoped>
.run-grid__actions {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
  flex-wrap: wrap;
}

.run-programs {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--sp-2) var(--sp-3);
  margin-bottom: var(--sp-3);
  padding: var(--sp-2) var(--sp-3);
  border-radius: var(--r-sm);
  background: var(--c-surface-soft);
  border: 1px solid var(--c-border);
  font-size: var(--fs-xs);
}

.run-programs__label {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  flex: 0 0 auto;
  color: var(--c-text-muted);
}

.run-programs__item {
  display: inline-flex;
  align-items: baseline;
  gap: 6px;
  min-width: 0;
  flex: 1 1 220px;
}

.run-programs__item b {
  flex: 0 0 auto;
  font-weight: 600;
  color: var(--c-brand-700);
}

.run-programs__path {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--c-text);
}

.run-programs__item.is-missing .run-programs__path {
  color: var(--c-warning-ink, #b4690e);
}

.run-grid__empty {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: var(--sp-5);
  border-radius: var(--r-md);
  background: var(--c-surface-soft);
  border: 1px dashed var(--c-border);
  font-size: var(--fs-sm);
  color: var(--c-text-muted);
}

/* 网格：宽度自适应，卡片最小 260px，屏幕宽时一排放 3～4 张 */
.run-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: var(--sp-3);
}

.run-card {
  display: flex;
  flex-direction: column;
  gap: var(--sp-2);
  min-height: 128px;
  padding: var(--sp-3) var(--sp-4);
  border: 1px solid var(--c-border);
  border-radius: var(--r-md);
  background: var(--c-surface);
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}

.run-card:hover {
  border-color: var(--c-brand-200, var(--c-border));
  box-shadow: var(--shadow-sm);
}

/* 运行中：左侧加一条品牌色提示线，扫一眼就知道在跑 */
.run-card.is-running {
  border-color: var(--c-success, #2f9e44);
  box-shadow: inset 3px 0 0 var(--c-success, #2f9e44);
}

.run-card.is-blocked {
  background: var(--c-surface-soft);
}

.run-card__head {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.run-card__name {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--fs-md);
  font-weight: 600;
  color: var(--c-ink-900);
}

.run-card__status {
  display: flex;
  align-items: center;
  gap: 5px;
  min-width: 0;
  font-size: var(--fs-xs);
  line-height: 1.5;
  color: var(--c-text-muted);
}

.run-card__status.is-live {
  color: var(--c-success-ink, #2b8a3e);
  font-variant-numeric: tabular-nums;
}

.run-card__status.is-blocked {
  color: var(--c-warning-ink, #b4690e);
}

.run-card__status.is-failed {
  color: var(--c-danger, #c92a2a);
}

.run-card__last {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.run-card__dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--c-border);
  flex: 0 0 auto;
}

.run-card__dot.is-alive {
  background: var(--c-success, #2f9e44);
  box-shadow: 0 0 0 3px rgb(47 158 68 / 14%);
}

.run-card__ops {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
  margin-top: auto;
}
</style>
