/**
 * 全局设置状态（程序路径等）。
 * 用途：
 * 1) 登录后拉一次设置，供主页/档案页/设置页共用，避免各页重复请求；
 * 2) `needsExecutableSetup` 为 true 时，MainLayout 弹出「去配置程序路径」提醒。
 * 不落 localStorage：设置以服务端为准，刷新即重新读取。
 */
import { computed, reactive } from "vue";
import { SettingsApi } from "./ApiUtils";

export const settingsState = reactive({
  ready: false,
  loading: false,
  /** 后端返回的完整设置对象 */
  data: null,
  error: "",
});

let loadPromise = null;

/**
 * 程序路径是否还需要配置：frps / frpc **都没有**可用程序时才为 true（配好任意一个就算就绪）。
 * 设置未加载完时不提示，避免闪一下。
 */
export const needsExecutableSetup = computed(
  () => settingsState.ready && !settingsState.data?.executableReady
);

/**
 * 确保设置已加载；force=true 时强制重读（保存后刷新）。
 * 并发调用共享同一个 Promise。
 */
export function ensureSettings({ force = false } = {}) {
  if (settingsState.ready && !force) {
    return Promise.resolve(settingsState.data);
  }
  if (!loadPromise || force) {
    loadPromise = load();
  }
  return loadPromise;
}

/** 真正的加载逻辑：失败只记录，不阻塞页面渲染 */
async function load() {
  settingsState.loading = true;
  settingsState.error = "";
  try {
    settingsState.data = await SettingsApi.get({ silent: true });
  } catch (error) {
    settingsState.error = error?.message || "读取系统设置失败";
  } finally {
    settingsState.loading = false;
    settingsState.ready = true;
  }
  return settingsState.data;
}

/** 保存程序路径并回写状态（设置页调用） */
export async function saveExecutablePaths(payload) {
  const updated = await SettingsApi.update(payload, { silent: true });
  settingsState.data = updated;
  settingsState.ready = true;
  return updated;
}
