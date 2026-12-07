<script setup>
/**
 * 通用区块卡片：白色圆角容器 + 标题行（图标 + 标题 + 副标题 + 右侧额外操作插槽）。
 * 页面里所有"一块内容"都用它，保证间距/圆角/描边一致。
 */
import AppIcon from "@/components/common/AppIcon.vue";

defineProps({
  title: { type: String, required: true },
  subtitle: { type: String, default: "" },
  icon: { type: String, default: "" },
  /** 去掉内边距，用于放表格等自带内边距的内容 */
  flush: { type: Boolean, default: false },
});
</script>

<template>
  <section class="section-card">
    <header class="section-card__head">
      <span v-if="icon" class="section-card__icon"><app-icon :name="icon" :size="17" /></span>
      <div class="section-card__titles">
        <h2>{{ title }}</h2>
        <p v-if="subtitle">{{ subtitle }}</p>
      </div>
      <div class="section-card__extra">
        <slot name="extra" />
      </div>
    </header>

    <div class="section-card__body" :class="{ 'is-flush': flush }">
      <slot />
    </div>
  </section>
</template>

<style scoped>
.section-card {
  display: flex;
  flex-direction: column;
  border-radius: var(--r-lg);
  background: var(--c-surface);
  border: 1px solid var(--c-border);
  box-shadow: var(--shadow-sm);
  overflow: hidden;
}

.section-card__head {
  display: flex;
  align-items: center;
  gap: var(--sp-3);
  padding: var(--sp-4) var(--sp-5);
  border-bottom: 1px solid var(--c-divider);
}

.section-card__icon {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  border-radius: var(--r-sm);
  background: var(--c-brand-050);
  color: var(--c-brand-600);
}

.section-card__titles {
  min-width: 0;
}

.section-card__titles h2 {
  font-size: var(--fs-md);
  font-weight: 650;
  letter-spacing: -0.01em;
  color: var(--c-ink-900);
  line-height: 1.3;
}

.section-card__titles p {
  margin-top: 1px;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

.section-card__extra {
  margin-left: auto;
  flex: 0 0 auto;
}

.section-card__body {
  flex: 1 1 auto;
  padding: var(--sp-5);
}

.section-card__body.is-flush {
  padding: 0;
}
</style>
