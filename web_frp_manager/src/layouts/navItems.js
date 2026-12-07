/**
 * 侧边导航分组配置：MainLayout 与移动端抽屉共用。
 * 新增页面时：路由表加一条 + 这里加一项（name 与路由 name 一致，用于高亮）。
 */
export const navGroups = [
  {
    title: "总览",
    items: [{ name: "dashboard", label: "概览", icon: "dashboard" }],
  },
  {
    title: "FRP 管理",
    items: [
      { name: "servers", label: "服务端管理", icon: "server" },
      { name: "clients", label: "客户端管理", icon: "client" },
      { name: "proxies", label: "代理总览", icon: "proxy" },
      { name: "monitor", label: "运行监控", icon: "activity" },
    ],
  },
  {
    title: "系统",
    items: [{ name: "settings", label: "系统设置", icon: "settings" }],
  },
];
