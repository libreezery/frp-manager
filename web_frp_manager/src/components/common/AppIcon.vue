<script setup>
/**
 * 内联 SVG 图标集：项目未引入 fontawesome / @vicons，
 * 这里用一套 24x24 描边图标（feather 风格）保证视觉统一且零依赖。
 * 新增图标：往 ICONS 里加一个 name → 内部路径字符串即可。
 */
import { computed } from "vue";

const props = defineProps({
  name: { type: String, required: true },
  size: { type: [Number, String], default: 18 },
  stroke: { type: [Number, String], default: 1.7 },
});

const ICONS = {
  dashboard:
    '<rect x="3.2" y="3.2" width="7.6" height="7.6" rx="2.2"/><rect x="13.2" y="3.2" width="7.6" height="7.6" rx="2.2"/><rect x="3.2" y="13.2" width="7.6" height="7.6" rx="2.2"/><rect x="13.2" y="13.2" width="7.6" height="7.6" rx="2.2"/>',
  server:
    '<rect x="3" y="3.5" width="18" height="7.5" rx="2.2"/><rect x="3" y="13" width="18" height="7.5" rx="2.2"/><path d="M7 7.25h.01M7 16.75h.01"/>',
  client:
    '<rect x="2.8" y="4" width="18.4" height="12.4" rx="2.4"/><path d="M8 20.4h8M12 16.4v4"/>',
  proxy:
    '<circle cx="6" cy="5.5" r="2.5"/><circle cx="18" cy="5.5" r="2.5"/><circle cx="12" cy="18.5" r="2.5"/><path d="M8.5 5.5h7M6 8v2.4c0 4.6 12 4.6 12 0V8"/>',
  settings:
    '<circle cx="12" cy="12" r="3.2"/><path d="M19.4 15a1.6 1.6 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.6 1.6 0 0 0-1.8-.3 1.6 1.6 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1A1.6 1.6 0 0 0 9 19.4a1.6 1.6 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.6 1.6 0 0 0 .3-1.8 1.6 1.6 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1A1.6 1.6 0 0 0 4.6 9a1.6 1.6 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.6 1.6 0 0 0 1.8.3H9a1.6 1.6 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.6 1.6 0 0 0 1 1.5 1.6 1.6 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.6 1.6 0 0 0-.3 1.8V9a1.6 1.6 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.6 1.6 0 0 0-1.5 1z"/>',
  activity: '<path d="M3 12.5h3.6l2.4-6.4 4 13 2.6-8.4 1.6 3.4H21"/>',
  refresh: '<path d="M20.5 12a8.5 8.5 0 1 1-2.7-6.2"/><path d="M20.8 4.2v5h-5"/>',
  logout:
    '<path d="M15 4.5h3a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2h-3"/><path d="M10.5 16 6.5 12l4-4"/><path d="M6.5 12H16"/>',
  user: '<circle cx="12" cy="8" r="3.8"/><path d="M4.5 20.5c.6-3.9 3.7-5.9 7.5-5.9s6.9 2 7.5 5.9"/>',
  lock: '<rect x="4.5" y="10.5" width="15" height="9.5" rx="2.4"/><path d="M8.2 10.5V7.6a3.8 3.8 0 0 1 7.6 0v2.9"/><path d="M12 14.4v2.2"/>',
  check: '<path d="M4.8 12.6l4.6 4.6L19.4 6.9"/>',
  arrowRight: '<path d="M4.8 12h14.4M13.2 6l6 6-6 6"/>',
  file: '<path d="M6.5 3.2h7.2l4.8 4.8v12.8H6.5z"/><path d="M13.4 3.4v4.9h4.9"/>',
  terminal:
    '<rect x="3" y="4.2" width="18" height="15.6" rx="2.4"/><path d="M7.2 9.4l3 2.9-3 2.9M12.8 15.6h4.4"/>',
  cpu: '<rect x="6.5" y="6.5" width="11" height="11" rx="2.2"/><path d="M9.8 3v3.5M14.2 3v3.5M9.8 17.5V21M14.2 17.5V21M3 9.8h3.5M3 14.2h3.5M17.5 9.8H21M17.5 14.2H21"/>',
  shield:
    '<path d="M12 3.2l7.2 2.8v6c0 4.4-3 7.6-7.2 9.2-4.2-1.6-7.2-4.8-7.2-9.2v-6z"/><path d="M9.2 12.2l2 2 3.6-3.8"/>',
  sparkle:
    '<path d="M11.5 3.5l1.8 4.5 4.5 1.8-4.5 1.8-1.8 4.5-1.8-4.5L5.2 9.8l4.5-1.8z"/><path d="M18.2 15.2l.8 2 2 .8-2 .8-.8 2-.8-2-2-.8 2-.8z"/>',
  clock: '<circle cx="12" cy="12" r="8.5"/><path d="M12 7.4V12l3.2 1.9"/>',
  link: '<path d="M9.5 14.5l5-5"/><path d="M11.2 7.2l1.4-1.4a3.9 3.9 0 1 1 5.5 5.5l-1.4 1.4"/><path d="M12.8 16.8l-1.4 1.4a3.9 3.9 0 1 1-5.5-5.5l1.4-1.4"/>',
  info: '<circle cx="12" cy="12" r="8.5"/><path d="M12 11v5.5M12 8.2h.01"/>',
  warning: '<path d="M12 4.2l8.6 15H3.4z"/><path d="M12 9.6v4.2M12 16.6h.01"/>',
  power: '<path d="M12 3.6v8"/><path d="M7.4 6.6a7.5 7.5 0 1 0 9.2 0"/>',
  menu: '<path d="M4 7h16M4 12h16M4 17h16"/>',
  folder:
    '<path d="M3.4 7.4a2 2 0 0 1 2-2h3.4l2 2.4h7.8a2 2 0 0 1 2 2v7.4a2 2 0 0 1-2 2H5.4a2 2 0 0 1-2-2z"/>',
  upload:
    '<path d="M12 16.2V4.6"/><path d="M7.2 9.4 12 4.6l4.8 4.8"/><path d="M4.6 16.2v2.2a2 2 0 0 0 2 2h10.8a2 2 0 0 0 2-2v-2.2"/>',
  edit: '<path d="M4.5 19.5h3.6l9.4-9.4a2.1 2.1 0 0 0 0-3l-.6-.6a2.1 2.1 0 0 0-3 0l-9.4 9.4z"/><path d="M13.8 7.6l2.6 2.6"/>',
};

const markup = computed(() => ICONS[props.name] || ICONS.info);
</script>

<template>
  <svg
    class="app-icon"
    :width="size"
    :height="size"
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    :stroke-width="stroke"
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
    v-html="markup"
  />
</template>

<style scoped>
.app-icon {
  display: inline-block;
  flex: 0 0 auto;
  vertical-align: -0.15em;
}
</style>
