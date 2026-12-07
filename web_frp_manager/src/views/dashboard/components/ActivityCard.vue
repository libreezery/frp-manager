<script setup>
/**
 * 最近活动卡：把运行实例的「启动 / 停止 / 退出」按时间倒序列出来。
 *
 * 为什么替换掉原来的「FRP 环境」卡：
 * 1) 环境卡里的程序路径与配置摘要，现在分别由「配置运行」网格里的运行程序条和每张配置卡承担，
 *    再留一张卡属于重复展示；
 * 2) 多进程多配置之后，用户真正缺的是「刚才谁起来了、谁挂了、为什么」——这正是 overview.runtime.recent；
 * 3) 失败原因直接写在这一行上，点「日志」就能看完整输出，排查路径最短。
 */
import { computed } from "vue";
import AppIcon from "@/components/common/AppIcon.vue";
import SectionCard from "@/components/common/SectionCard.vue";

const props = defineProps({
  /** overview.runtime.recent（ProcessDTO 列表） */
  recent: { type: Array, default: () => [] },
  loading: { type: Boolean, default: false },
  /** 最多展示几条 */
  limit: { type: Number, default: 8 },
});

const emit = defineEmits(["log", "rerun", "refresh"]);

/** 只取最近的若干条，避免卡片过长 */
const items = computed(() => props.recent.slice(0, props.limit));

/** 状态 → 标签样式：失败红、自己退出黄、手动停止中性 */
function statusTagType(status) {
  if (status === "FAILED") {
    return "error";
  }
  if (status === "EXITED") {
    return "warning";
  }
  return "default";
}

/** 角色中文名 */
function roleLabel(role) {
  return role === "frps" ? "服务端" : "客户端";
}
</script>

<template>
  <section-card title="最近活动" subtitle="进程的启动、停止与退出记录" icon="activity">
    <template #extra>
      <n-button size="small" quaternary :loading="loading" @click="emit('refresh')">
        <template #icon><app-icon name="refresh" :size="15" /></template>
        刷新
      </n-button>
    </template>

    <n-skeleton v-if="loading && !recent.length" :repeat="3" text />

    <div v-else-if="!items.length" class="activity__empty">
      <app-icon name="info" :size="15" />
      还没有运行记录，去上面的「配置运行」挑一套启动试试。
    </div>

    <ul v-else class="activity">
      <li v-for="item in items" :key="item.id" class="activity-row">
        <n-tag size="small" round :bordered="false" :type="statusTagType(item.status)">
          {{ item.statusLabel }}
        </n-tag>
        <n-tag size="tiny" round :bordered="false" :type="item.role === 'frps' ? 'info' : 'warning'">
          {{ roleLabel(item.role) }}
        </n-tag>
        <span class="activity-row__name" :title="item.profileName">{{ item.profileName }}</span>
        <span class="activity-row__time">{{ item.startedAt.slice(5, 16) }}</span>
        <span class="activity-row__msg" :title="item.message">{{ item.message || "—" }}</span>
        <div class="activity-row__ops">
          <n-button size="tiny" quaternary @click="emit('log', item)">日志</n-button>
          <n-button v-if="!item.alive" size="tiny" secondary @click="emit('rerun', item)">再运行</n-button>
        </div>
      </li>
    </ul>
  </section-card>
</template>

<style scoped>
.activity__empty {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: var(--sp-4);
  border-radius: var(--r-md);
  background: var(--c-surface-soft);
  border: 1px dashed var(--c-border);
  font-size: var(--fs-sm);
  color: var(--c-text-muted);
}

.activity {
  display: flex;
  flex-direction: column;
  gap: var(--sp-2);
}

.activity-row {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
  padding: var(--sp-2) var(--sp-3);
  border-radius: var(--r-sm);
  background: var(--c-surface-soft);
  font-size: var(--fs-sm);
}

.activity-row__name {
  flex: 0 0 auto;
  max-width: 132px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 550;
  color: var(--c-ink-900);
}

.activity-row__time {
  flex: 0 0 auto;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
  font-variant-numeric: tabular-nums;
}

.activity-row__msg {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

.activity-row__ops {
  display: flex;
  gap: 4px;
  flex: 0 0 auto;
}
</style>
