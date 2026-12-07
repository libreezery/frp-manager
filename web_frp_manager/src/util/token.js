/**
 * 登录态 token 的本地存取（单独成文件，供 ApiUtils 与 authStore 共用，避免循环依赖）。
 * 只存 token 字符串，不存密码；key 变更时同时改本文件与后端无关（后端只认 Bearer）。
 */
const TOKEN_KEY = "frpm.token";

/** 读取本地 token，无值返回空字符串 */
export function getToken() {
  try {
    return window.localStorage.getItem(TOKEN_KEY) || "";
  } catch {
    return "";
  }
}

/** 写入 token（登录成功/初始化成功后调用） */
export function setToken(token) {
  try {
    window.localStorage.setItem(TOKEN_KEY, token);
  } catch {
    /* 隐私模式写入失败时忽略，本次会话仍可用内存态 */
  }
}

/** 清除 token（退出登录 / token 失效时调用） */
export function clearToken() {
  try {
    window.localStorage.removeItem(TOKEN_KEY);
  } catch {
    /* ignore */
  }
}
