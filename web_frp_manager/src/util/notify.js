/**
 * 全局提示桥：让纯 JS 模块（如 ApiUtils）也能弹 naive-ui 的 message，
 * 而不必把组件上下文一路透传。
 * - 由 FeedbackBridge.vue 在 n-message-provider 内注册真正的实现
 * - 未注册时降级为 console，保证脱离组件树也不报错
 * - 401 统一由 authStore 在启动时注册的 unauthorized 处理器负责跳登录
 */
const fallbackToast = (content, type = "info") => console.warn(`[${type}] ${content}`);

const state = {
  toast: fallbackToast,
  unauthorized: null,
};

/** 注册提示实现（FeedbackBridge 调用），并返回注销函数 */
export function setToastHandler(handler) {
  state.toast = typeof handler === "function" ? handler : fallbackToast;
  return () => {
    state.toast = fallbackToast;
  };
}

/** 注册 token 失效处理器（main.js 调用），负责清登录态并跳登录页 */
export function setUnauthorizedHandler(handler) {
  state.unauthorized = typeof handler === "function" ? handler : null;
}

/** 弹出成功提示 */
export function notifySuccess(content) {
  state.toast(content, "success");
}

/** 弹出警告提示 */
export function notifyWarning(content) {
  state.toast(content, "warning");
}

/** 弹出错误提示 */
export function notifyError(content) {
  state.toast(content, "error");
}

/** 触发登录失效处理；未注册时静默（首屏请求尚未建立会话属于正常情况） */
export function emitUnauthorized() {
  if (state.unauthorized) {
    state.unauthorized();
  }
}
