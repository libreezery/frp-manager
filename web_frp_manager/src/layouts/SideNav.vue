<script setup>
/**
 * 侧边导航：深色品牌栏 + 分组菜单 + 底部用户卡。
 * 1) 菜单项来自 layouts/navItems.js，按 route.name 高亮；
 * 2) 点击后 emit navigate，供移动端抽屉关闭自己；
 * 3) 底部用户卡展示当前账号，并提供退出登录。
 */
import { computed, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import AppIcon from "@/components/common/AppIcon.vue";
import BrandMark from "@/components/common/BrandMark.vue";
import { currentDisplayName, logout } from "@/util/authStore";
import { notifySuccess } from "@/util/notify";
import { navGroups } from "./navItems";

const emit = defineEmits(["navigate"]);
const route = useRoute();
const router = useRouter();
const signingOut = ref(false);

const username = currentDisplayName;
const initial = computed(() => (username.value || "?").slice(0, 1).toUpperCase());

/** 当前路由名，用于菜单高亮（子路由也能命中父菜单） */
const activeName = computed(() => route.name);

/** 关闭移动端抽屉后退出登录 */
async function handleLogout() {
  signingOut.value = true;
  try {
    await logout();
    notifySuccess("已退出登录");
    router.replace({ name: "login" });
  } finally {
    signingOut.value = false;
  }
}
</script>

<template>
  <aside class="side-nav">
    <div class="side-nav__brand">
      <BrandMark :size="34" />
      <div class="side-nav__brand-text">
        <strong>FRP 管理器</strong>
        <span>Reverse Proxy Console</span>
      </div>
    </div>

    <nav class="side-nav__menu">
      <div v-for="group in navGroups" :key="group.title" class="side-nav__group">
        <p class="side-nav__group-title">{{ group.title }}</p>
        <router-link
          v-for="item in group.items"
          :key="item.name"
          :to="{ name: item.name }"
          class="side-nav__item"
          :class="{ 'is-active': activeName === item.name }"
          @click="emit('navigate')"
        >
          <app-icon :name="item.icon" :size="18" />
          <span>{{ item.label }}</span>
          <span v-if="activeName === item.name" class="side-nav__item-dot" />
        </router-link>
      </div>
    </nav>

    <div class="side-nav__user">
      <div class="side-nav__avatar">{{ initial }}</div>
      <div class="side-nav__user-meta">
        <strong class="truncate">{{ username }}</strong>
        <span>管理员</span>
      </div>
      <button class="side-nav__logout" :disabled="signingOut" title="退出登录" @click="handleLogout">
        <app-icon name="logout" :size="17" />
      </button>
    </div>
  </aside>
</template>

<style scoped>
.side-nav {
  display: flex;
  flex-direction: column;
  width: 100%;
  height: 100%;
  padding: var(--sp-5) var(--sp-3) var(--sp-4);
  background: var(--g-brand);
  color: var(--c-text-inverse);
  overflow: hidden;
}

/* ==================== 品牌 ==================== */
.side-nav__brand {
  display: flex;
  align-items: center;
  gap: var(--sp-3);
  padding: 0 var(--sp-2) var(--sp-5);
}

.side-nav__brand-text {
  display: flex;
  flex-direction: column;
  line-height: 1.25;
  min-width: 0;
}

.side-nav__brand-text strong {
  font-size: var(--fs-md);
  font-weight: 650;
  letter-spacing: -0.01em;
}

.side-nav__brand-text span {
  font-size: 10px;
  letter-spacing: 0.12em;
  text-transform: uppercase;
  color: rgba(185, 200, 207, 0.75);
  white-space: nowrap;
}

/* ==================== 菜单 ==================== */
.side-nav__menu {
  flex: 1 1 auto;
  overflow-y: auto;
  padding-right: 2px;
}

.side-nav__group + .side-nav__group {
  margin-top: var(--sp-4);
}

.side-nav__group-title {
  padding: 0 var(--sp-3) var(--sp-2);
  font-size: 10px;
  font-weight: 600;
  letter-spacing: 0.16em;
  text-transform: uppercase;
  color: rgba(185, 200, 207, 0.6);
}

.side-nav__item {
  position: relative;
  display: flex;
  align-items: center;
  gap: var(--sp-3);
  margin-bottom: 2px;
  padding: 9px var(--sp-3);
  border-radius: var(--r-sm);
  font-size: var(--fs-base);
  font-weight: 500;
  color: rgba(226, 238, 242, 0.82);
  transition: background 0.18s ease, color 0.18s ease, transform 0.18s ease;
}

.side-nav__item:hover {
  background: rgba(255, 255, 255, 0.08);
  color: #ffffff;
}

.side-nav__item.is-active {
  background: rgba(255, 255, 255, 0.14);
  color: #ffffff;
  box-shadow: inset 0 0 0 1px rgba(255, 255, 255, 0.12);
}

.side-nav__item-dot {
  position: absolute;
  right: 10px;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--c-rose-300);
  box-shadow: 0 0 0 3px rgba(226, 174, 185, 0.22);
}

/* ==================== 底部用户卡 ==================== */
.side-nav__user {
  display: flex;
  align-items: center;
  gap: var(--sp-3);
  margin-top: var(--sp-4);
  padding: var(--sp-2);
  border-radius: var(--r-md);
  background: rgba(255, 255, 255, 0.07);
  border: 1px solid rgba(255, 255, 255, 0.09);
}

.side-nav__avatar {
  display: grid;
  place-items: center;
  width: 32px;
  height: 32px;
  border-radius: var(--r-sm);
  background: var(--g-rose);
  color: #46222a;
  font-size: var(--fs-sm);
  font-weight: 700;
  flex: 0 0 auto;
}

.side-nav__user-meta {
  display: flex;
  flex-direction: column;
  line-height: 1.3;
  min-width: 0;
  flex: 1 1 auto;
}

.side-nav__user-meta strong {
  font-size: var(--fs-sm);
  font-weight: 600;
}

.side-nav__user-meta span {
  font-size: 11px;
  color: rgba(185, 200, 207, 0.75);
}

.side-nav__logout {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  border: none;
  border-radius: var(--r-sm);
  background: transparent;
  color: rgba(226, 238, 242, 0.7);
  cursor: pointer;
  transition: background 0.18s ease, color 0.18s ease;
}

.side-nav__logout:hover:not(:disabled) {
  background: rgba(255, 255, 255, 0.12);
  color: #ffffff;
}

.side-nav__logout:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
</style>
