<script setup>
/**
 * 运行日志弹窗：展示某个实例的日志尾巴（默认 300 行）。
 *
 * 为什么要有：frp 的报错（端口被占用、token 不对、DNS 失败）只会写在 stdout 里，
 * 页面上给一个「看得见的不该翻文件」的入口，排查快很多。
 * 日志正文统一交给公共件 LogConsole 渲染，样式与「启动失败」里的日志框保持一致。
 */
import { computed } from "vue";
import AppIcon from "@/components/common/AppIcon.vue";
import LogConsole from "@/components/common/LogConsole.vue";

const props = defineProps({
  show: { type: Boolean, default: false },
  title: { type: String, default: "运行日志" },
  logFile: { type: String, default: "" },
  content: { type: String, default: "" },
  loading: { type: Boolean, default: false },
  errorMessage: { type: String, default: "" },
});

const emit = defineEmits(["update:show"]);

/** 读不到内容时把原因/忙碌状态写进日志框，而不是留一片空白 */
const body = computed(() => {
  if (props.loading) {
    return "正在读取日志…";
  }
  if (props.errorMessage) {
    return props.errorMessage;
  }
  return props.content;
});
</script>

<template>
  <n-modal
    :show="show"
    preset="card"
    :style="{ width: '760px', maxWidth: '96vw' }"
    :bordered="false"
    @update:show="(value) => emit('update:show', value)"
  >
    <div class="log">
      <header class="log__head">
        <span class="log__icon"><app-icon name="terminal" :size="18" /></span>
        <div class="log__title">
          <h2>{{ title }}</h2>
          <p class="mono" :title="logFile">{{ logFile || "—" }}</p>
        </div>
      </header>
      <log-console
        :text="body"
        max-height="52vh"
        empty-text="（日志为空：进程可能还没输出任何内容）"
      />
    </div>
  </n-modal>
</template>

<style scoped>
.log {
  display: flex;
  flex-direction: column;
  gap: var(--sp-3);
}

.log__head {
  display: flex;
  align-items: flex-start;
  gap: var(--sp-2);
}

.log__icon {
  display: grid;
  place-items: center;
  width: 32px;
  height: 32px;
  border-radius: var(--r-sm);
  background: var(--c-brand-050);
  color: var(--c-brand-600);
  flex: 0 0 auto;
}

.log__title {
  min-width: 0;
}

.log__head h2 {
  font-size: var(--fs-md);
  font-weight: 650;
  color: var(--c-ink-900);
}

.log__head p {
  margin-top: 2px;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
  word-break: break-all;
}

.mono {
  font-family: var(--font-mono);
}
</style>
