/* ==================== 路由表 ====================
 * /setup  首次初始化账号（后端已初始化时自动跳走）
 * /login  登录
 * /       主布局（侧栏 + 顶栏），子路由为各业务页
 * 守卫逻辑集中在 beforeEach：先确保首屏探测完成，再按「未初始化 / 未登录 / 已登录」分流。
 */
import { createRouter, createWebHistory } from "vue-router";
import { authState, ensureAuthState } from "@/util/authStore";

const routes = [
  {
    path: "/setup",
    name: "setup",
    component: () => import("@/views/auth/SetupView.vue"),
    meta: { title: "初始化账号", guestOnly: true },
  },
  {
    path: "/login",
    name: "login",
    component: () => import("@/views/auth/LoginView.vue"),
    meta: { title: "登录", guestOnly: true },
  },
  {
    path: "/",
    component: () => import("@/layouts/MainLayout.vue"),
    meta: { requiresAuth: true },
    children: [
      {
        path: "",
        name: "dashboard",
        component: () => import("@/views/dashboard/DashboardView.vue"),
        meta: { title: "概览", requiresAuth: true },
      },
      {
        path: "servers",
        name: "servers",
        component: () => import("@/views/profiles/ProfilesView.vue"),
        meta: {
          title: "服务端管理",
          requiresAuth: true,
          role: "frps",
          desc: "frps 程序与配置文件，可保存多套并随时切换",
        },
      },
      {
        path: "clients",
        name: "clients",
        component: () => import("@/views/profiles/ProfilesView.vue"),
        meta: {
          title: "客户端管理",
          requiresAuth: true,
          role: "frpc",
          desc: "frpc 程序与配置文件，可保存多套并随时切换",
        },
      },
      {
        path: "proxies",
        name: "proxies",
        component: () => import("@/views/proxies/ProxiesOverviewView.vue"),
        meta: {
          title: "代理总览",
          requiresAuth: true,
          desc: "所有客户端配置里的代理规则，按配置分组展示",
        },
      },
      {
        path: "monitor",
        name: "monitor",
        component: () => import("@/views/monitor/MonitorView.vue"),
        meta: {
          title: "运行监控",
          requiresAuth: true,
          desc: "frps 面板的代理在线状态、连接数与流量",
        },
      },
      {
        path: "settings",
        name: "settings",
        component: () => import("@/views/settings/SettingsView.vue"),
        meta: { title: "系统设置", requiresAuth: true, desc: "运行程序路径与存储位置" },
      },
    ],
  },
  { path: "/:pathMatch(.*)*", redirect: { name: "dashboard" } },
];

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes,
  scrollBehavior: () => ({ top: 0 }),
});

router.beforeEach(async (to) => {
  await ensureAuthState();
  const { initialized, loggedIn, offline } = authState;

  // 后端不可达：允许停在登录页（由登录页给出排障提示与重试入口）
  if (offline) {
    return to.meta.guestOnly && to.name === "login" ? true : { name: "login" };
  }
  if (!initialized) {
    return to.name === "setup" ? true : { name: "setup" };
  }
  if (!loggedIn) {
    return to.name === "login" ? true : { name: "login" };
  }
  if (to.meta.guestOnly) {
    return { name: "dashboard" };
  }
  return true;
});

router.afterEach((to) => {
  document.title = to.meta?.title ? `${to.meta.title} · FRP 管理器` : "FRP 管理器";
});

export default router;
