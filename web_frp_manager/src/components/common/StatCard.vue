<script setup>
/**
 * 统计卡：指标数字 + 图标 + 说明。
 * tone 控制图标底色与数字强调色，四种取值分别对应品牌蓝、玫瑰粉、青绿、暖沙。
 */
import { computed } from "vue";
import AppIcon from "@/components/common/AppIcon.vue";

const props = defineProps({
  label: { type: String, required: true },
  value: { type: [Number, String], default: 0 },
  suffix: { type: String, default: "" },
  icon: { type: String, default: "activity" },
  hint: { type: String, default: "" },
  tone: { type: String, default: "brand" },
  loading: { type: Boolean, default: false },
});

const toneClass = computed(() => `tone-${props.tone}`);
</script>

<template>
  <article class="stat-card" :class="toneClass">
    <span class="stat-card__accent" />
    <header class="stat-card__head">
      <span class="stat-card__icon"><app-icon :name="icon" :size="17" /></span>
      <span class="stat-card__label">{{ label }}</span>
    </header>

    <div class="stat-card__value">
      <n-skeleton v-if="loading" text width="52px" height="30px" />
      <template v-else>
        <strong>{{ value }}</strong>
        <span v-if="suffix" class="stat-card__suffix">{{ suffix }}</span>
      </template>
    </div>

    <p v-if="hint" class="stat-card__hint">{{ hint }}</p>
  </article>
</template>

<style scoped>
.stat-card {
  position: relative;
  padding: var(--sp-4) var(--sp-5) var(--sp-5);
  border-radius: var(--r-lg);
  background: var(--c-surface);
  border: 1px solid var(--c-border);
  box-shadow: var(--shadow-sm);
  overflow: hidden;
  transition: transform 0.2s ease, box-shadow 0.2s ease, border-color 0.2s ease;
}

.stat-card:hover {
  transform: translateY(-2px);
  box-shadow: var(--shadow-md);
  border-color: var(--c-brand-200);
}

.stat-card__accent {
  position: absolute;
  inset: 0 auto 0 0;
  width: 3px;
  background: var(--tone-accent);
}

.stat-card__head {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
}

.stat-card__icon {
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  border-radius: var(--r-sm);
  background: var(--tone-soft);
  color: var(--tone-ink);
}

.stat-card__label {
  font-size: var(--fs-sm);
  font-weight: 500;
  color: var(--c-text-secondary);
}

.stat-card__value {
  display: flex;
  align-items: baseline;
  gap: 4px;
  margin-top: var(--sp-3);
}

.stat-card__value strong {
  font-size: var(--fs-3xl);
  font-weight: 680;
  line-height: 1;
  letter-spacing: -0.03em;
  color: var(--c-ink-900);
  font-variant-numeric: tabular-nums;
}

.stat-card__suffix {
  font-size: var(--fs-sm);
  color: var(--c-text-muted);
}

.stat-card__hint {
  margin-top: var(--sp-2);
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

/* ==================== 色调 ==================== */
.tone-brand {
  --tone-accent: var(--c-brand-600);
  --tone-soft: var(--c-brand-100);
  --tone-ink: var(--c-brand-700);
}

.tone-rose {
  --tone-accent: var(--c-rose-500);
  --tone-soft: var(--c-rose-100);
  --tone-ink: var(--c-rose-600);
}

.tone-teal {
  --tone-accent: var(--c-success);
  --tone-soft: var(--c-success-bg);
  --tone-ink: var(--c-success);
}

.tone-sand {
  --tone-accent: var(--c-warning);
  --tone-soft: var(--c-sand);
  --tone-ink: var(--c-warning);
}
</style>
