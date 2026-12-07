import "./styles/global.css";

import { createApp } from "vue";
import naive from "naive-ui";
import App from "./App.vue";
import router from "./router";
import { resetLocalAuth } from "./util/authStore";
import { setUnauthorizedHandler } from "./util/notify";

// 全局注册 naive-ui 全部组件：本项目所有业务 UI 只来自 naive-ui，页面内不再逐个 import
const app = createApp(App);

app.use(naive);
app.use(router);

// token 失效（HTTP 401）时统一清登录态并回登录页，避免各页面重复处理
setUnauthorizedHandler(() => {
  resetLocalAuth();
  if (router.currentRoute.value.name !== "login") {
    router.replace({ name: "login" });
  }
});

app.mount("#app");
