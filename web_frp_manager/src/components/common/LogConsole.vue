<script setup>
/**
 * 日志框（终端样式，通用件）。
 *
 * 为什么抽成公共组件：运行日志弹窗、启动失败提示都要展示 frp 的原始输出，
 * 深色等宽 + 可滚动 + 可复制这套样式写两遍必然走样；颜色统一用 theme.css 的 token。
 *
 * 用法：
 *   <log-console :text="tail" title="frpc 运行日志" :subtitle="message" max-height="320px" />
 */
import { ref } from "vue";
import AppIcon from "@/components/common/AppIcon.vue";

const props = defineProps({
  /** 日志正文（后端已去掉 ANSI 颜色码） */
  text: { type: String, default: "" },
  /** 标题（可空，空则不显示头部） */
  title: { type: String, default: "" },
  /** 副标题：一般放「结论」或日志文件路径 */
  subtitle: { type: String, default: "" },
  /** 正文最大高度 */
  maxHeight: { type: String, default: "300px" },
  /** 没有内容时的占位文案 */
  emptyText: { type: String, default: "（没有输出）" },
});

const copied = ref(false);

/** 复制全文，失败不弹错（浏览器非 https 时 clipboard 可能不可用） */
async function copy() {
  if (!props.text) {
    return;
  }
  try {
    await navigator.clipboard.writeText(props.text);
    copied.value = true;
    window.setTimeout(() => {
      copied.value = false;
    }, 1600);
  } catch {
    copied.value = false;
  }
}
</script>

<template>
  <div class="log-console">
    <div v-if="title || subtitle" class="log-console__head">
      <div class="log-console__meta">
        <p v-if="title" class="log-console__title">{{ title }}</p>
        <p v-if="subtitle" class="log-console__subtitle">{{ subtitle }}</p>
      </div>
      <n-button v-if="text" size="tiny" quaternary @click="copy">
        <template #icon><app-icon name="file" :size="13" /></template>
        {{ copied ? "已复制" : "复制" }}
      </n-button>
    </div>
    <pre class="log-console__body" :style="{ maxHeight }">{{ text || emptyText }}</pre>
  </div>
</template>

<style scoped>
.log-console {
  display: flex;
  flex-direction: column;
  gap: var(--sp-2);
}

.log-console__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--sp-2);
}

.log-console__meta {
  min-width: 0;
}

.log-console__title {
  font-size: var(--fs-xs);
  font-weight: 650;
  color: var(--c-ink-900);
}

.log-console__subtitle {
  margin-top: 2px;
  font-size: var(--fs-xs);
  line-height: 1.6;
  color: var(--c-text-muted);
  word-break: break-word;
}

.log-console__body {
  margin: 0;
  padding: var(--sp-3);
  overflow: auto;
  border-radius: var(--r-sm);
  background: var(--c-brand-900);
  color: #d9e6ec;
  font-family: var(--font-mono);
  font-size: 12px;
  line-height: 1.65;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
