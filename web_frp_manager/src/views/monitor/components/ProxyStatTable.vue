<script setup>
/**
 * 代理运行状态表（数据来自 frps 面板 /api/proxy/{type}）。
 *
 * 为什么手写 table 而不是 n-data-table：列少、要整行可点（点行加载趋势），
 * 手写样式与页面其它卡片更统一，也省掉一份列定义与 render 函数。
 */
import { formatBytes, formatNumber } from "@/util/format";

defineProps({
  proxies: { type: Array, default: () => [] },
  /** 当前选中（正在看趋势）的代理名 */
  selectedName: { type: String, default: "" },
  loading: { type: Boolean, default: false },
});

const emit = defineEmits(["select"]);

/** 代理类型展示名 */
const TYPE_LABELS = {
  tcp: "TCP",
  udp: "UDP",
  http: "HTTP",
  https: "HTTPS",
  stcp: "STCP",
  xtcp: "XTCP",
  sudp: "SUDP",
  tcpmux: "TCPMUX",
};

/** 类型标签 */
function typeLabel(type) {
  return TYPE_LABELS[type] || String(type || "").toUpperCase();
}

/** 入口展示：端口类看 remotePort，域名类看 customDomains */
function entryText(proxy) {
  if (proxy.remotePort) {
    return `远端端口 ${proxy.remotePort}`;
  }
  return proxy.customDomains || "—";
}
</script>

<template>
  <div class="stat-table__wrap">
    <n-skeleton v-if="loading && !proxies.length" :repeat="4" text />

    <p v-else-if="!proxies.length" class="stat-table__empty">
      面板里还没有代理记录。启动带 [[proxies]] 的 frpc 配置后，这里会显示每个代理的在线状态与流量。
    </p>

    <table v-else class="stat-table">
      <thead>
        <tr>
          <th>代理名</th>
          <th>类型</th>
          <th>状态</th>
          <th class="is-num">连接数</th>
          <th class="is-num">今日入站</th>
          <th class="is-num">今日出站</th>
          <th>入口</th>
          <th>最近启动</th>
          <th></th>
        </tr>
      </thead>
      <tbody>
        <tr
          v-for="proxy in proxies"
          :key="`${proxy.type}-${proxy.name}`"
          :class="{ 'is-active': proxy.name === selectedName }"
          @click="emit('select', proxy)"
        >
          <td class="mono stat-table__name">{{ proxy.name }}</td>
          <td><span class="stat-table__type">{{ typeLabel(proxy.type) }}</span></td>
          <td>
            <n-tag size="small" :bordered="false" :type="proxy.online ? 'success' : 'default'">
              {{ proxy.online ? "在线" : "离线" }}
            </n-tag>
          </td>
          <td class="is-num">{{ formatNumber(proxy.curConns) }}</td>
          <td class="is-num">{{ formatBytes(proxy.todayTrafficIn) }}</td>
          <td class="is-num">{{ formatBytes(proxy.todayTrafficOut) }}</td>
          <td class="stat-table__entry">{{ entryText(proxy) }}</td>
          <td class="stat-table__time">{{ proxy.lastStartTime || "—" }}</td>
          <td>
            <n-button size="tiny" quaternary @click.stop="emit('select', proxy)">趋势</n-button>
          </td>
        </tr>
      </tbody>
    </table>
  </div>
</template>

<style scoped>
.stat-table__wrap {
  overflow-x: auto;
}

.stat-table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--fs-xs);
}

.stat-table th {
  padding: 8px 10px;
  text-align: left;
  white-space: nowrap;
  font-weight: 600;
  color: var(--c-text-muted);
  border-bottom: 1px solid var(--c-border);
  background: var(--c-surface-soft);
}

.stat-table td {
  padding: 9px 10px;
  color: var(--c-text);
  border-bottom: 1px solid var(--c-divider);
  white-space: nowrap;
}

.stat-table tbody tr {
  cursor: pointer;
  transition: background 0.15s ease;
}

.stat-table tbody tr:hover {
  background: var(--c-brand-050);
}

.stat-table tbody tr.is-active {
  background: var(--c-brand-050);
  box-shadow: inset 3px 0 0 var(--c-brand-500);
}

.stat-table .is-num {
  text-align: right;
}

.stat-table__name {
  font-weight: 600;
  color: var(--c-brand-700);
}

.stat-table__type {
  padding: 1px 7px;
  border-radius: var(--r-xs);
  background: var(--c-surface-soft);
  border: 1px solid var(--c-border);
  font-size: 11px;
  color: var(--c-text-secondary);
}

.stat-table__entry {
  color: var(--c-text-secondary);
}

.stat-table__time {
  color: var(--c-text-muted);
}

.stat-table__empty {
  margin: 0;
  padding: var(--sp-6) var(--sp-4);
  text-align: center;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}
</style>
