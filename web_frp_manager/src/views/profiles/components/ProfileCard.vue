<script setup>
/**
 * 档案卡片：展示一条配置档案的状态与操作入口。
 * 1) 顶部：名称 + 配置来源（表单配置 / 表单配置 · 写回原文件 / 本地文件）+ 运行中标签，有提示时显示警告图标；
 * 2) 中部：**配置内容摘要**（服务端地址、代理条数、代理类型分布 TCP/HTTP…、token 状态，
 *    以及前几条代理的「类型 + 名称 + 本地 → 远端」预览），不再展示文件路径——
 *    路径是运维细节，用户真正关心的是"这套配置指向哪、暴露了什么"；路径仍可在「配置」预览里看到；
 * 3) 底部：更新时间/PID、自启开关与操作按钮（运行或停止 / 配置 / 日志 / 编辑 / 删除）。
 *
 * 自启：开启后管理台启动时自动运行，并由后台心跳每 5 分钟检查一次是否还在运行；
 * 用户手动停止的档案本次不再自动拉起（需要手动运行或重启管理台）。
 * 注意：不再有「启用中」的概念——多套配置可以同时运行，不存在"当前那一套"。
 * 只负责展示与事件上报，不直接调接口。
 */
import { computed } from "vue";
import AppIcon from "@/components/common/AppIcon.vue";

const props = defineProps({
  profile: { type: Object, required: true },
  /** 正在启动中（按钮 loading） */
  starting: { type: Boolean, default: false },
  /** 正在停止中（按钮 loading） */
  stopping: { type: Boolean, default: false },
  /** 正在切换自启开关（开关 loading） */
  togglingAuto: { type: Boolean, default: false },
});

const emit = defineEmits(["preview", "run", "stop", "log", "edit", "remove", "auto-start"]);

/** 摘要里的代理列表（没有就是空数组） */
const proxies = computed(() => {
  const list = props.profile.summary?.proxies;
  return Array.isArray(list) ? list : [];
});

/** 代理类型分布，如「TCP 2 · HTTP 1」——一眼看出这套配置暴露了哪些协议 */
const typeBreakdown = computed(() => {
  if (!proxies.value.length) {
    return "";
  }
  const counter = new Map();
  proxies.value.forEach((proxy) => {
    const type = String(proxy.type || "tcp").toUpperCase();
    counter.set(type, (counter.get(type) || 0) + 1);
  });
  return Array.from(counter, ([type, count]) => `${type} ${count}`).join(" · ");
});

/** 代理明细预览（最多 3 条，避免卡片被撑高） */
const proxyPreview = computed(() =>
  proxies.value.slice(0, 3).map((proxy, index) => ({
    key: `${proxy.name || "proxy"}-${index}`,
    type: String(proxy.type || "tcp").toUpperCase(),
    name: proxy.name || "未命名",
    local: `${proxy.localIP || "127.0.0.1"}:${proxy.localPort ?? "-"}`,
    remote: proxy.remotePort ? String(proxy.remotePort) : proxy.customDomains || "—",
  }))
);

/** 未展示的代理条数 */
const proxyMore = computed(() => Math.max(0, proxies.value.length - proxyPreview.value.length));

/**
 * 配置摘要 chips：从后端 summary 里挑用户看得懂的信息。
 * tone: normal（普通）/ warn（需要注意，如未配置 token）
 */
const summaryChips = computed(() => {
  const summary = props.profile.summary;
  // 没有摘要：文件缺失，或格式（yaml 等）暂不支持解析——直说，别显示一堆"未配 token"误导
  if (!summary || !Object.keys(summary).length) {
    return [
      {
        key: "none",
        label: props.profile.configExists ? "该格式暂不支持摘要" : "配置缺失",
        tone: "warn",
      },
    ];
  }
  const chips = [];
  if (props.profile.role === "frps") {
    if (summary.bindPort) {
      chips.push({ key: "bindPort", label: `监听端口 ${summary.bindPort}` });
    }
    if (summary.dashboardPort) {
      // 面板开启与否直接决定「运行监控」能不能用，顺手标明鉴权状态
      chips.push({
        key: "dashboard",
        label: `面板 ${summary.dashboardPort}${summary.dashboardAuthConfigured ? "（已鉴权）" : "（无鉴权）"}`,
      });
    }
    if (summary.vhostHTTPPort) {
      chips.push({ key: "vhost", label: `HTTP 端口 ${summary.vhostHTTPPort}` });
    }
    if (summary.vhostHTTPSPort) {
      chips.push({ key: "vhttps", label: `HTTPS 端口 ${summary.vhostHTTPSPort}` });
    }
    if (summary.subDomainHost) {
      chips.push({ key: "subHost", label: `子域名 ${summary.subDomainHost}` });
    }
  } else {
    if (summary.serverAddr) {
      chips.push({
        key: "server",
        label: `${summary.serverAddr}:${summary.serverPort ?? "-"}`,
      });
    }
    const proxyCount = Array.isArray(summary.proxies) ? summary.proxies.length : 0;
    chips.push({ key: "proxies", label: proxyCount ? `${proxyCount} 个代理` : "暂无代理" });
    if (typeBreakdown.value) {
      chips.push({ key: "types", label: typeBreakdown.value });
    }
  }
  chips.push({
    key: "token",
    label: summary.tokenConfigured ? "已配 token" : "未配 token",
    tone: summary.tokenConfigured ? "normal" : "warn",
  });
  return chips;
});
</script>

<template>
  <article class="profile-card" :class="{ 'is-running': profile.running }">
    <header class="profile-card__head">
      <div class="profile-card__title">
        <h3>{{ profile.name }}</h3>
        <n-tag size="small" round :bordered="false" :type="profile.configMode === 'MANAGED' ? 'warning' : 'default'">
          {{ profile.configMode === "MANAGED"
            ? (profile.writeBack ? "表单配置 · 写回原文件" : "表单配置")
            : "本地文件" }}
        </n-tag>
        <n-tag v-if="profile.running" size="small" round :bordered="false" type="success">
          运行中<template v-if="profile.pid"> · PID {{ profile.pid }}</template>
        </n-tag>
        <n-tag v-if="profile.autoStart" size="small" round :bordered="false" type="info">自启</n-tag>
      </div>

      <n-tooltip v-if="profile.warnings?.length" trigger="hover">
        <template #trigger>
          <span class="profile-card__warn"><app-icon name="warning" :size="16" /></span>
        </template>
        <div class="warn-tip">
          <p v-for="item in profile.warnings" :key="item">{{ item }}</p>
        </div>
      </n-tooltip>
    </header>

    <div class="profile-card__summary">
      <span
        v-for="chip in summaryChips"
        :key="chip.key"
        class="sum-chip"
        :class="{ 'is-warn': chip.tone === 'warn' }"
      >
        {{ chip.label }}
      </span>
    </div>

    <!-- 代理明细预览：类型 + 名称 + 本地 → 远端 -->
    <div v-if="proxyPreview.length" class="proxy-mini">
      <div v-for="row in proxyPreview" :key="row.key" class="proxy-mini__row">
        <span class="proxy-mini__type">{{ row.type }}</span>
        <span class="proxy-mini__name" :title="row.name">{{ row.name }}</span>
        <span class="proxy-mini__path mono">{{ row.local }} → {{ row.remote }}</span>
      </div>
      <p v-if="proxyMore" class="proxy-mini__more">还有 {{ proxyMore }} 条代理，点「配置」查看全部</p>
    </div>

    <p v-if="profile.remark" class="profile-card__remark">{{ profile.remark }}</p>

    <footer class="profile-card__foot">
      <span class="profile-card__meta">
        <app-icon name="clock" :size="13" />
        {{ profile.updatedAt || profile.createdAt || "—" }}
        <template v-if="profile.pid">· PID {{ profile.pid }}</template>
      </span>

      <div class="profile-card__actions">
        <!-- 自启开关：开启后开机自动运行 + 心跳守护；就地点，不走编辑弹窗 -->
        <n-tooltip trigger="hover" placement="top">
          <template #trigger>
            <span class="auto-start">
              <n-switch
                size="small"
                :value="profile.autoStart"
                :loading="togglingAuto"
                @update:value="(value) => emit('auto-start', { profile, enabled: value })"
              />
              <span class="auto-start__label" :class="{ 'is-on': profile.autoStart }">自启</span>
            </span>
          </template>
          开启后：管理台启动时自动运行，运行期间每 5 分钟检查一次，掉线自动拉起。
          手动停止后本次不再自动拉起，重启管理台或手动运行后恢复。
        </n-tooltip>
        <n-button
          v-if="profile.running"
          size="tiny"
          secondary
          type="error"
          :loading="stopping"
          @click="emit('stop', profile)"
        >
          停止
        </n-button>
        <n-button
          v-else
          size="tiny"
          type="primary"
          strong
          :loading="starting"
          :disabled="!profile.configExists"
          @click="emit('run', profile)"
        >
          运行
        </n-button>
        <n-button size="tiny" quaternary @click="emit('preview', profile)">配置</n-button>
        <n-button size="tiny" quaternary :disabled="!profile.running" @click="emit('log', profile)">日志</n-button>
        <n-button size="tiny" quaternary @click="emit('edit', profile)">编辑</n-button>
        <n-button size="tiny" quaternary type="error" @click="emit('remove', profile)">删除</n-button>
      </div>
    </footer>
  </article>
</template>

<style scoped>
.profile-card {
  display: flex;
  flex-direction: column;
  gap: var(--sp-3);
  padding: var(--sp-4) var(--sp-5);
  border-radius: var(--r-lg);
  background: var(--c-surface);
  border: 1px solid var(--c-border);
  box-shadow: var(--shadow-sm);
  transition: border-color 0.2s ease, box-shadow 0.2s ease, transform 0.2s ease;
}

.profile-card:hover {
  transform: translateY(-2px);
  box-shadow: var(--shadow-md);
}

.profile-card.is-running {
  border-color: var(--c-success, #2f9e44);
  box-shadow: inset 3px 0 0 var(--c-success, #2f9e44), var(--shadow-sm);
}

.profile-card__head {
  display: flex;
  align-items: flex-start;
  gap: var(--sp-2);
}

.profile-card__title {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--sp-2);
  min-width: 0;
}

.profile-card__title h3 {
  font-size: var(--fs-md);
  font-weight: 650;
  letter-spacing: -0.01em;
  color: var(--c-ink-900);
}

.profile-card__warn {
  display: grid;
  place-items: center;
  margin-left: auto;
  color: var(--c-warning);
  cursor: help;
}

.warn-tip {
  max-width: 260px;
  font-size: var(--fs-xs);
  line-height: 1.7;
}

/* 配置摘要 chips：替代原来的文件路径行 */
.profile-card__summary {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  min-width: 0;
}

.sum-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 9px;
  border-radius: 999px;
  background: var(--c-surface-soft);
  border: 1px solid var(--c-border);
  font-size: var(--fs-xs);
  color: var(--c-text);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.sum-chip.is-warn {
  border-color: var(--c-warning-border, #f0d9a8);
  background: var(--c-warning-bg, #fdf6e7);
  color: var(--c-warning-ink, #b4690e);
}

/* 代理明细预览 */
.proxy-mini {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: var(--sp-2) var(--sp-3);
  border-radius: var(--r-sm);
  background: var(--c-surface-soft);
  border: 1px solid var(--c-border);
}

.proxy-mini__row {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  font-size: var(--fs-xs);
}

.proxy-mini__type {
  flex: 0 0 auto;
  padding: 0 6px;
  border-radius: 999px;
  background: var(--c-brand-050);
  color: var(--c-brand-700);
  font-family: var(--font-mono);
  font-size: 10px;
  line-height: 16px;
  letter-spacing: 0.02em;
}

.proxy-mini__name {
  flex: 0 1 auto;
  max-width: 40%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 550;
  color: var(--c-ink-900);
}

.proxy-mini__path {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--c-text-muted);
}

.proxy-mini__more {
  margin-top: 2px;
  font-size: 11px;
  color: var(--c-text-muted);
}

.profile-card__remark {
  font-size: var(--fs-xs);
  color: var(--c-text-secondary);
  line-height: 1.6;
}

.profile-card__foot {
  display: flex;
  flex-wrap: wrap;
  gap: var(--sp-2);
  align-items: center;
  justify-content: space-between;
  margin-top: auto;
  padding-top: var(--sp-3);
  border-top: 1px solid var(--c-divider);
}

.profile-card__meta {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

.profile-card__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  align-items: center;
}

/* 自启开关：小号开关 + 文字，和右侧按钮同高 */
.auto-start {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  margin-right: 2px;
  cursor: pointer;
}

.auto-start__label {
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
  user-select: none;
}

.auto-start__label.is-on {
  color: var(--c-brand-700);
  font-weight: 600;
}
</style>
