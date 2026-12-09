<script setup>
/**
 * 「尚未配置运行程序」提醒弹窗。
 * 进入管理台时若系统设置里 frps / frpc **都没有**可用程序（任一配好就不再提醒），由 MainLayout 弹出，
 * 引导用户去系统设置填写；也可以「稍后再说」，本次会话不再打扰。
 */
import AppIcon from "@/components/common/AppIcon.vue";

defineProps({
  show: { type: Boolean, default: false },
});

const emit = defineEmits(["update:show", "goSettings"]);
</script>

<template>
  <n-modal
    :show="show"
    preset="card"
    :style="{ width: '480px', maxWidth: '94vw' }"
    :bordered="false"
    @update:show="(value) => emit('update:show', value)"
  >
    <div class="setup-hint">
      <span class="setup-hint__icon"><app-icon name="terminal" :size="24" /></span>
      <h2>还没有配置运行程序</h2>
      <p>
        管理台至少需要一个 frps 或 frpc 可执行文件才能启动对应角色的配置（只跑客户端就只配 frpc）。
        程序路径是全局设置，与「配置档案」相互独立——档案只负责各自的配置文件。
      </p>
      <ul class="setup-hint__list">
        <li><app-icon name="check" :size="14" />到「系统设置」填写需要的 frps / frpc 程序路径（任一个即可）</li>
        <li><app-icon name="check" :size="14" />可以直接点「选择」挑本机文件，或「上传」把程序文件传上去</li>
        <li><app-icon name="check" :size="14" />配置好后再去服务端/客户端管理配置</li>
      </ul>
    </div>

    <template #footer>
      <div class="setup-hint__footer">
        <n-button quaternary @click="emit('update:show', false)">稍后再说</n-button>
        <n-button type="primary" strong @click="emit('goSettings')">
          <template #icon><app-icon name="settings" :size="15" /></template>
          去系统设置
        </n-button>
      </div>
    </template>
  </n-modal>
</template>

<style scoped>
.setup-hint {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--sp-2);
}

.setup-hint__icon {
  display: grid;
  place-items: center;
  width: 48px;
  height: 48px;
  border-radius: var(--r-md);
  background: var(--c-brand-100);
  color: var(--c-brand-700);
}

.setup-hint h2 {
  margin-top: var(--sp-2);
  font-size: var(--fs-lg);
  font-weight: 680;
  letter-spacing: -0.01em;
  color: var(--c-ink-900);
}

.setup-hint p {
  font-size: var(--fs-sm);
  line-height: 1.7;
  color: var(--c-text-secondary);
}

.setup-hint__list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-top: var(--sp-2);
  padding: var(--sp-3);
  border-radius: var(--r-md);
  background: var(--c-surface-soft);
  border: 1px dashed var(--c-border);
}

.setup-hint__list li {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
  font-size: var(--fs-xs);
  color: var(--c-text);
}

.setup-hint__list li :deep(svg) {
  color: var(--c-brand-500);
}

.setup-hint__footer {
  display: flex;
  justify-content: flex-end;
  gap: var(--sp-2);
}
</style>
