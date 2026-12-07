<script setup>
/**
 * 配置内容预览弹窗：只负责展示文本，不请求数据。
 * 父组件传入 path/text/loading（本地文件读盘内容，或表单配置存库的 JSON）。
 * editable=true 时底部显示「编辑配置」按钮，点击只抛 edit 事件——跳哪个路由由父组件决定，
 * 这样组件本身仍不知道角色与路由，档案页/概览页可复用。
 */
import AppIcon from "@/components/common/AppIcon.vue";

defineProps({
  show: { type: Boolean, default: false },
  path: { type: String, default: "" },
  text: { type: String, default: "" },
  loading: { type: Boolean, default: false },
  editable: { type: Boolean, default: false },
});

const emit = defineEmits(["update:show", "edit"]);
</script>

<template>
  <n-modal
    :show="show"
    preset="card"
    title="配置内容预览"
    :style="{ width: '720px', maxWidth: '96vw' }"
    :bordered="false"
    @update:show="(value) => emit('update:show', value)"
  >
    <p class="preview-path mono">{{ path || "—" }}</p>
    <n-spin :show="loading">
      <pre class="preview-code mono">{{ text || "加载中…" }}</pre>
    </n-spin>
    <template v-if="editable" #footer>
      <div class="preview-ops">
        <n-button size="small" quaternary @click="emit('update:show', false)">关闭</n-button>
        <n-button size="small" type="primary" strong @click="emit('edit')">
          <template #icon><app-icon name="edit" :size="14" /></template>
          编辑配置
        </n-button>
      </div>
    </template>
  </n-modal>
</template>

<style scoped>
.preview-ops {
  display: flex;
  justify-content: flex-end;
  gap: var(--sp-2);
}

.preview-path {
  margin-bottom: var(--sp-2);
  padding: 6px 10px;
  border-radius: var(--r-xs);
  background: var(--c-surface-soft);
  border: 1px dashed var(--c-border);
  font-size: var(--fs-xs);
  color: var(--c-brand-700);
  word-break: break-all;
}

.preview-code {
  max-height: 460px;
  margin: 0;
  padding: var(--sp-4);
  overflow: auto;
  border-radius: var(--r-sm);
  background: var(--c-brand-900);
  color: #d9e6ec;
  font-size: 12px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
