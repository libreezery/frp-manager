<script setup>
/**
 * 主布局：左侧固定导航 + 顶部工具条 + 内容区。
 * 1) 桌面端：SideNav 常驻（var(--w-sidebar)），内容区自适应居中；
 * 2) 移动端（<1024px）：侧栏收进 n-drawer，由顶栏汉堡按钮唤出；
 * 3) 顶栏展示当前页面标题/描述、本机时间、账号下拉菜单；
 * 4) 首次进入时引导选「数据存放位置」（数据库/上传程序/配置都放在那儿），
 *    未配置任何运行程序（frps/frpc 都没有）时再弹「去配置程序路径」提醒（两者不同时弹）。
 */
import { computed, h, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { NDropdown } from "naive-ui";
import AppIcon from "@/components/common/AppIcon.vue";
import ExecutableSetupModal from "@/components/common/ExecutableSetupModal.vue";
import StorageRootSetupModal from "@/components/common/StorageRootSetupModal.vue";
import { currentDisplayName, logout } from "@/util/authStore";
import { notifySuccess, notifyWarning } from "@/util/notify";
import { ensureSettings, needsExecutableSetup, settingsState } from "@/util/settingsStore";
import SideNav from "./SideNav.vue";

const route = useRoute();
const router = useRouter();
const drawerVisible = ref(false);
const now = ref(new Date());
let timer = null;

// 未配置运行程序时的提醒弹窗
const setupHintVisible = ref(false);
const setupHintDismissed = ref(false);

// 首次进入时的「数据存放位置」引导
const rootSetupVisible = ref(false);
const rootHintDismissed = ref(false);

const pageTitle = computed(() => route.meta?.title || "概览");
const pageDesc = computed(() => route.meta?.desc || "");
const username = currentDisplayName;
/** 设置页自身不显示「去配置」横幅，避免自己提醒自己 */
const showSetupBanner = computed(() => needsExecutableSetup.value && route.name !== "settings");

/** 顶栏时间：每分钟刷新一次，避免每秒重渲染整页 */
const clockText = computed(() =>
  now.value.toLocaleString("zh-CN", {
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    hour12: false,
  })
);

const userMenuOptions = [
  { key: "profile", label: "当前账号", disabled: true },
  { key: "divider", type: "divider" },
  { key: "logout", label: "退出登录", icon: () => h(AppIcon, { name: "logout", size: 16 }) },
];

/** 下拉菜单：目前只有退出登录，后续可加修改密码 */
async function handleUserMenu(key) {
  if (key !== "logout") {
    return;
  }
  await logout();
  notifySuccess("已退出登录");
  router.replace({ name: "login" });
}

onMounted(() => {
  timer = window.setInterval(() => {
    now.value = new Date();
  }, 60_000);
  // 拉取设置，空则稍后由 watch 弹出「去配置程序路径」提醒
  ensureSettings();
});

/** 设置缺失且当前不在设置页时弹出提醒；用户选「稍后」后本次会话不再弹 */
watch(
  [needsExecutableSetup, () => route.name, rootSetupVisible],
  ([missing, name, rootVisible]) => {
    // 根目录引导优先：两个弹窗不同时出现，叠在一起分不清先后
    if (missing && name !== "settings" && !rootVisible && !setupHintDismissed.value) {
      setupHintVisible.value = true;
    }
  },
  { immediate: true }
);

/**
 * 首次进入：从没确认过数据根目录时弹一次引导。
 * rootConfigured=false 只会在「默认位置 + 无引导文件 + 没确认过」时出现。
 */
watch(
  [() => settingsState.ready, () => settingsState.data?.rootConfigured],
  ([ready, configured]) => {
    if (ready && configured === false && !rootHintDismissed.value) {
      rootSetupVisible.value = true;
    }
  },
  { immediate: true }
);

/** 根目录引导：换了目录 → 提醒重启；用默认位置 → 直接关闭 */
function handleRootApplied(result) {
  rootHintDismissed.value = true;
  if (result?.restartRequired) {
    notifyWarning("存储位置已切换，重启管理台服务后生效");
  }
}

function handleRootConfirmed() {
  rootHintDismissed.value = true;
}

/** 关闭根目录引导（稍后再说）：本次会话不再弹 */
function dismissRootSetup() {
  rootSetupVisible.value = false;
  rootHintDismissed.value = true;
}

/** 关闭提醒：稍后再说（本次会话不再提示） */
function dismissSetupHint() {
  setupHintVisible.value = false;
  setupHintDismissed.value = true;
}

/** 去系统设置配置程序路径 */
function goSettings() {
  setupHintVisible.value = false;
  setupHintDismissed.value = true;
  router.push({ name: "settings" });
}

onBeforeUnmount(() => {
  if (timer) {
    window.clearInterval(timer);
  }
});
</script>

<template>
  <div class="layout">
    <div class="layout__sidebar">
      <side-nav />
    </div>

    <n-drawer v-model:show="drawerVisible" placement="left" :width="264" :show-header="false">
      <n-drawer-content body-content-style="padding:0" :native-scrollbar="false">
        <side-nav @navigate="drawerVisible = false" />
      </n-drawer-content>
    </n-drawer>

    <div class="layout__main">
      <header class="topbar">
        <button class="topbar__menu" title="打开菜单" @click="drawerVisible = true">
          <app-icon name="menu" :size="20" />
        </button>

        <div class="topbar__title">
          <h1>{{ pageTitle }}</h1>
          <p v-if="pageDesc">{{ pageDesc }}</p>
        </div>

        <div class="topbar__right">
          <span class="topbar__clock">
            <app-icon name="clock" :size="15" />
            {{ clockText }}
          </span>

          <n-dropdown :options="userMenuOptions" trigger="click" placement="bottom-end" @select="handleUserMenu">
            <button class="topbar__user">
              <span class="topbar__avatar">{{ username.slice(0, 1).toUpperCase() }}</span>
              <span class="topbar__username truncate">{{ username }}</span>
            </button>
          </n-dropdown>
        </div>
      </header>

      <main class="layout__content">
        <div class="layout__container">
          <n-alert v-if="showSetupBanner" type="warning" :bordered="false" class="layout__setup-banner">
            还没有配置任何运行程序（frps / frpc 至少配一个），请先到「系统设置」填写程序路径。
            <template #action>
              <n-button size="small" secondary @click="goSettings">去配置</n-button>
            </template>
          </n-alert>

          <router-view v-slot="{ Component }">
            <transition name="fade-slide" mode="out-in">
              <component :is="Component" />
            </transition>
          </router-view>
        </div>
      </main>
    </div>

    <storage-root-setup-modal
      :show="rootSetupVisible"
      mode="welcome"
      @update:show="(value) => (value ? (rootSetupVisible = value) : dismissRootSetup())"
      @applied="handleRootApplied"
      @confirmed="handleRootConfirmed"
    />

    <executable-setup-modal
      :show="setupHintVisible"
      @update:show="(value) => (value ? (setupHintVisible = value) : dismissSetupHint())"
      @go-settings="goSettings"
    />
  </div>
</template>

<style scoped>
.layout {
  display: flex;
  min-height: 100vh;
  background: var(--c-bg);
}

.layout__sidebar {
  position: sticky;
  top: 0;
  flex: 0 0 var(--w-sidebar);
  width: var(--w-sidebar);
  height: 100vh;
  z-index: var(--z-topbar);
}

.layout__main {
  display: flex;
  flex-direction: column;
  flex: 1 1 auto;
  min-width: 0;
}

/* ==================== 顶栏 ==================== */
.topbar {
  position: sticky;
  top: 0;
  display: flex;
  align-items: center;
  gap: var(--sp-3);
  height: var(--h-topbar);
  padding: 0 var(--sp-6);
  background: rgba(255, 255, 255, 0.86);
  backdrop-filter: saturate(1.4) blur(10px);
  border-bottom: 1px solid var(--c-border);
  z-index: calc(var(--z-topbar) - 10);
}

.topbar__menu {
  display: none;
  place-items: center;
  width: 36px;
  height: 36px;
  border: 1px solid var(--c-border);
  border-radius: var(--r-sm);
  background: var(--c-surface);
  color: var(--c-text-secondary);
  cursor: pointer;
}

.topbar__title h1 {
  font-size: var(--fs-lg);
  font-weight: 650;
  letter-spacing: -0.01em;
  color: var(--c-ink-900);
  line-height: 1.2;
}

.topbar__title p {
  margin-top: 2px;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

.topbar__right {
  display: flex;
  align-items: center;
  gap: var(--sp-3);
  margin-left: auto;
}

.topbar__clock {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 5px 10px;
  border-radius: var(--r-pill);
  background: var(--c-brand-050);
  color: var(--c-brand-700);
  font-size: var(--fs-xs);
  font-variant-numeric: tabular-nums;
}

.topbar__user {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
  padding: 4px 10px 4px 4px;
  border: 1px solid var(--c-border);
  border-radius: var(--r-pill);
  background: var(--c-surface);
  cursor: pointer;
  transition: border-color 0.18s ease, box-shadow 0.18s ease;
}

.topbar__user:hover {
  border-color: var(--c-brand-300);
  box-shadow: var(--shadow-xs);
}

.topbar__avatar {
  display: grid;
  place-items: center;
  width: 26px;
  height: 26px;
  border-radius: 50%;
  background: var(--g-brand-soft);
  color: #ffffff;
  font-size: var(--fs-xs);
  font-weight: 700;
}

.topbar__username {
  max-width: 120px;
  font-size: var(--fs-sm);
  font-weight: 500;
  color: var(--c-text);
}

/* ==================== 内容区 ==================== */
.layout__content {
  flex: 1 1 auto;
  padding: var(--sp-6);
}

.layout__container {
  width: 100%;
  max-width: var(--w-content-max);
  margin: 0 auto;
}

.layout__setup-banner {
  margin-bottom: var(--sp-4);
  border-radius: var(--r-md);
}

/* ==================== 响应式 ==================== */
@media (max-width: 1024px) {
  .layout__sidebar {
    display: none;
  }

  .topbar__menu {
    display: grid;
  }

  .topbar {
    padding: 0 var(--sp-4);
  }

  .layout__content {
    padding: var(--sp-4);
  }

  .topbar__clock {
    display: none;
  }
}

@media (max-width: 560px) {
  .topbar__username {
    display: none;
  }
}
</style>
