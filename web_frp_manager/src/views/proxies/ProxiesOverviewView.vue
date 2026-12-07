<script setup>
/**
 * 代理总览页：把所有 frpc 配置里的 proxies 按配置分组展示（只读）。
 *
 * 为什么是总览而不是编辑页：
 * 1) 代理属于「某一份 frpc 配置」，写入必须走配置档案（语义校验 → JSON 落盘），
 *    这里直接改等于绕开校验，容易出现跑不起来的配置；
 * 2) 多套 frpc 并行后，用户需要的是「全局看一眼谁暴露了哪些入口」；
 * 3) 每组右上角给「编辑配置」直接跳到档案表单，所以并不牺牲可编辑性。
 */
import { computed, onMounted, ref } from "vue";
import { useRouter } from "vue-router";
import AppIcon from "@/components/common/AppIcon.vue";
import { ProxyApi } from "@/util/ApiUtils";

const router = useRouter();

const loading = ref(true);
const errorMessage = ref("");
const data = ref(null);
const keyword = ref("");

/** 统计（后端给） */
const stats = computed(() => data.value?.stats || {});

/** 按关键词过滤：配置名 / 代理名 / 类型 / 域名 命中即保留 */
const groups = computed(() => {
  const list = data.value?.groups || [];
  const text = keyword.value.trim().toLowerCase();
  if (!text) {
    return list;
  }
  return list
    .map((group) => ({
      ...group,
      proxies: (group.proxies || []).filter((proxy) =>
        [proxy.name, proxy.type, proxy.customDomains, proxy.localIP]
          .filter(Boolean)
          .some((value) => String(value).toLowerCase().includes(text))
      ),
    }))
    .filter((group) => group.proxies.length || group.profileName.toLowerCase().includes(text));
});

/** 拉取代理总览 */
async function loadOverview() {
  loading.value = true;
  errorMessage.value = "";
  try {
    data.value = await ProxyApi.overview({ silent: true });
  } catch (error) {
    errorMessage.value = error?.message || "加载代理总览失败";
  } finally {
    loading.value = false;
  }
}

/** 跳到「客户端管理」并直接打开这套配置的编辑弹窗（?edit=<id>） */
function editProfile(profileId) {
  router.push({ name: "clients", query: { edit: String(profileId) } });
}

/** 本地地址展示：localIP:localPort */
function localText(proxy) {
  return `${proxy.localIP || "127.0.0.1"}:${proxy.localPort ?? "-"}`;
}

/** 远端入口：端口类显示端口，域名类显示域名 */
function remoteText(proxy) {
  if (proxy.remotePort) {
    return `远端端口 ${proxy.remotePort}`;
  }
  return proxy.customDomains || "—";
}

onMounted(() => loadOverview());
</script>

<template>
  <div class="proxies">
    <header class="proxies__head">
      <div>
        <h1 class="page-title">代理总览</h1>
        <p class="page-subtitle">
          所有客户端配置里的代理规则，按配置分组展示；改规则请点对应分组的「编辑配置」。
        </p>
      </div>
      <div class="proxies__tools">
        <n-input
          v-model:value="keyword"
          size="small"
          clearable
          placeholder="搜索名称 / 类型 / 域名"
          class="proxies__search"
        />
        <n-button size="small" secondary :loading="loading" @click="loadOverview">
          <template #icon><app-icon name="refresh" :size="15" /></template>
          刷新
        </n-button>
      </div>
    </header>

    <n-alert v-if="errorMessage" type="error" :bordered="false" class="proxies__alert">
      {{ errorMessage }}
      <template #action>
        <n-button size="small" secondary @click="loadOverview">重试</n-button>
      </template>
    </n-alert>

    <section class="proxies__stats">
      <span><b>{{ stats.profileCount ?? 0 }}</b> 套客户端配置</span>
      <span><b>{{ stats.proxyCount ?? 0 }}</b> 个代理</span>
      <span><b>{{ stats.runningCount ?? 0 }}</b> 个在运行</span>
    </section>

    <n-skeleton v-if="loading && !data" :repeat="6" text />

    <div v-else-if="!groups.length" class="proxies__empty">
      <app-icon name="info" :size="16" />
      <template v-if="keyword">没有匹配「{{ keyword }}」的代理</template>
      <template v-else>
        还没有客户端配置里的代理规则，先到「客户端管理」新增一套并添加代理。
      </template>
      <n-button size="small" secondary @click="router.push({ name: 'clients' })">去客户端管理</n-button>
    </div>

    <!-- ==================== 按配置分组 ==================== -->
    <section v-for="group in groups" :key="group.profileId" class="group">
      <header class="group__head">
        <div class="group__title">
          <h2>{{ group.profileName }}</h2>
          <n-tag v-if="group.running" size="tiny" round :bordered="false" type="success">
            运行中 · PID {{ group.pid }}
          </n-tag>
          <n-tag size="tiny" round :bordered="false">{{ group.proxyCount }} 个代理</n-tag>
        </div>
        <n-button size="tiny" quaternary @click="editProfile(group.profileId)">
          编辑配置
          <template #icon><app-icon name="arrowRight" :size="13" /></template>
        </n-button>
      </header>

      <p class="group__path mono" :title="group.configPath">{{ group.configPath || "—" }}</p>

      <div v-if="group.hint" class="group__hint">
        <app-icon name="warning" :size="13" />{{ group.hint }}
      </div>

      <!-- 代理行 -->
      <div v-else class="proxy-table">
        <div class="proxy-table__head">
          <span>名称</span>
          <span>类型</span>
          <span>本地地址</span>
          <span>远端入口</span>
          <span>备注</span>
        </div>
        <div v-for="proxy in group.proxies" :key="`${group.profileId}-${proxy.name}`" class="proxy-row">
          <span class="proxy-row__name" :title="proxy.name">{{ proxy.name || "—" }}</span>
          <span class="proxy-row__type">{{ (proxy.type || "-").toUpperCase() }}</span>
          <span class="proxy-row__mono">{{ localText(proxy) }}</span>
          <span class="proxy-row__mono">{{ remoteText(proxy) }}</span>
          <span class="proxy-row__remark" :title="proxy.remark">{{ proxy.remark || "—" }}</span>
        </div>
      </div>
    </section>
  </div>
</template>

<style scoped>
.proxies {
  display: flex;
  flex-direction: column;
  gap: var(--sp-4);
}

.proxies__head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--sp-3);
  flex-wrap: wrap;
}

.proxies__tools {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
}

.proxies__search {
  width: 220px;
}

.proxies__alert {
  border-radius: var(--r-md);
}

.proxies__stats {
  display: flex;
  align-items: center;
  gap: var(--sp-4);
  padding: var(--sp-2) var(--sp-4);
  border-radius: var(--r-md);
  background: var(--c-surface-soft);
  border: 1px solid var(--c-border);
  font-size: var(--fs-sm);
  color: var(--c-text-muted);
}

.proxies__stats b {
  color: var(--c-ink-900);
  font-variant-numeric: tabular-nums;
}

.proxies__empty {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
  flex-wrap: wrap;
  padding: var(--sp-6) var(--sp-5);
  border-radius: var(--r-lg);
  background: var(--c-surface);
  border: 1px dashed var(--c-border);
  font-size: var(--fs-sm);
  color: var(--c-text-muted);
}

/* ==================== 分组 ==================== */
.group {
  padding: var(--sp-4);
  border-radius: var(--r-lg);
  background: var(--c-surface);
  border: 1px solid var(--c-border);
  box-shadow: var(--shadow-sm);
}

.group__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--sp-2);
}

.group__title {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
  min-width: 0;
  flex-wrap: wrap;
}

.group__title h2 {
  font-size: var(--fs-md);
  font-weight: 650;
  color: var(--c-ink-900);
}

.group__path {
  margin-top: 2px;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.group__hint {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: var(--sp-3);
  padding: var(--sp-2) var(--sp-3);
  border-radius: var(--r-sm);
  background: var(--c-surface-soft);
  font-size: var(--fs-xs);
  color: var(--c-warning-ink, #b4690e);
}

/* ==================== 代理表 ==================== */
.proxy-table {
  margin-top: var(--sp-3);
  border: 1px solid var(--c-border);
  border-radius: var(--r-sm);
  overflow: hidden;
}

.proxy-table__head,
.proxy-row {
  display: grid;
  grid-template-columns: minmax(0, 1.2fr) 88px minmax(0, 1fr) minmax(0, 1.1fr) minmax(0, 1fr);
  gap: var(--sp-2);
  align-items: center;
  padding: var(--sp-2) var(--sp-3);
  font-size: var(--fs-xs);
}

.proxy-table__head {
  background: var(--c-surface-soft);
  border-bottom: 1px solid var(--c-border);
  color: var(--c-text-muted);
  font-weight: 600;
}

.proxy-row + .proxy-row {
  border-top: 1px dashed var(--c-border);
}

.proxy-row__name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 550;
  color: var(--c-ink-900);
}

.proxy-row__type {
  justify-self: start;
  padding: 1px 8px;
  border-radius: 999px;
  background: var(--c-brand-050);
  color: var(--c-brand-700);
  font-family: var(--font-mono);
  font-size: 11px;
  letter-spacing: 0.02em;
}

.proxy-row__mono {
  font-family: var(--font-mono);
  color: var(--c-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.proxy-row__remark {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--c-text-muted);
}

@media (max-width: 880px) {
  .proxy-table__head {
    display: none;
  }

  .proxy-row {
    grid-template-columns: minmax(0, 1fr) auto;
    row-gap: 4px;
  }

  .proxy-row__remark {
    grid-column: 1 / -1;
  }
}
</style>
