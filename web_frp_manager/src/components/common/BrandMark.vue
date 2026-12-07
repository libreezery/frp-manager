<script setup>
/**
 * 品牌标识：渐变圆角方块 + 白色 "F" 形回环 + 玫瑰粉节点，
 * 表达「正向入口 → 反向代理 → 内网节点」。
 * 纯 SVG，无外部图片资源，缩放不失真。
 */
defineProps({
  size: { type: [Number, String], default: 34 },
});
</script>

<template>
  <svg
    class="brand-mark"
    :width="size"
    :height="size"
    viewBox="0 0 40 40"
    fill="none"
    aria-hidden="true"
  >
    <defs>
      <linearGradient id="brandMarkGrad" x1="4" y1="2" x2="36" y2="38" gradientUnits="userSpaceOnUse">
        <stop offset="0" stop-color="#2e5265" />
        <stop offset="0.55" stop-color="#3f6b83" />
        <stop offset="1" stop-color="#5f98b0" />
      </linearGradient>
    </defs>
    <rect width="40" height="40" rx="11.5" fill="url(#brandMarkGrad)" />
    <path
      d="M13 11.8v16.4M13 12.6h8.6a4.4 4.4 0 0 1 0 8.8h-4.2"
      stroke="#ffffff"
      stroke-width="2.5"
      stroke-linecap="round"
    />
    <circle cx="28.2" cy="27.4" r="3.5" fill="#e2aeb9" />
  </svg>
</template>

<style scoped>
.brand-mark {
  display: block;
  flex: 0 0 auto;
  filter: drop-shadow(0 6px 14px rgba(27, 45, 54, 0.28));
}
</style>
