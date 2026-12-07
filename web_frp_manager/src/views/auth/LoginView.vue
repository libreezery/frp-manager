<script setup>
/**
 * 登录页：账号密码登录。
 * 1) 表单基础校验交给 n-form rules，提交时再二次触发；
 * 2) 失败信息就地展示（不用全局 toast 顶掉输入焦点）；
 * 3) 后端不可达时展示排障提示与「重试连接」，不误跳到初始化页。
 */
import { reactive, ref } from "vue";
import { useRouter } from "vue-router";
import AppIcon from "@/components/common/AppIcon.vue";
import { authState, ensureAuthState, loginWithPassword } from "@/util/authStore";
import AuthShell from "./AuthShell.vue";

const router = useRouter();
const formRef = ref(null);
const loading = ref(false);
const retrying = ref(false);
const errorMessage = ref("");

const model = reactive({ username: "", password: "" });

const rules = {
  username: [{ required: true, message: "请输入用户名", trigger: ["input", "blur"] }],
  password: [{ required: true, message: "请输入密码", trigger: ["input", "blur"] }],
};

/** 提交登录：校验 → 请求 → 成功后进主页，失败就地提示 */
async function handleSubmit() {
  errorMessage.value = "";
  try {
    await formRef.value?.validate();
  } catch {
    return;
  }
  loading.value = true;
  try {
    await loginWithPassword(model.username.trim(), model.password);
    router.replace({ name: "dashboard" });
  } catch (error) {
    errorMessage.value = error?.message || "登录失败，请重试";
  } finally {
    loading.value = false;
  }
}

/** 后端未启动时重新探测（成功后守卫会把用户放行） */
async function handleRetry() {
  retrying.value = true;
  try {
    await ensureAuthState({ force: true });
    if (!authState.offline) {
      router.replace({ name: authState.initialized ? "login" : "setup" });
    }
  } finally {
    retrying.value = false;
  }
}
</script>

<template>
  <auth-shell title="欢迎回来" subtitle="使用管理员账号登录，进入 FRP 统一管理台">
    <n-alert v-if="authState.offline" type="error" :bordered="false" class="login-offline">
      <template #header>无法连接服务</template>
      <p class="offline-text">{{ authState.offlineMessage }}</p>
      <n-button size="small" secondary :loading="retrying" @click="handleRetry">重试连接</n-button>
    </n-alert>

    <n-form ref="formRef" :model="model" :rules="rules" label-placement="top" size="large" @keyup.enter="handleSubmit">
      <n-form-item label="用户名" path="username">
        <n-input v-model:value="model.username" placeholder="请输入用户名" autocomplete="username">
          <template #prefix><app-icon name="user" :size="16" class="input-icon" /></template>
        </n-input>
      </n-form-item>

      <n-form-item label="密码" path="password">
        <n-input
          v-model:value="model.password"
          type="password"
          show-password-on="click"
          placeholder="请输入密码"
          autocomplete="current-password"
        >
          <template #prefix><app-icon name="lock" :size="16" class="input-icon" /></template>
        </n-input>
      </n-form-item>

      <n-alert v-if="errorMessage" type="error" :bordered="false" class="login-error">
        {{ errorMessage }}
      </n-alert>

      <n-button type="primary" size="large" block strong :loading="loading" class="login-submit" @click="handleSubmit">
        登录
      </n-button>
    </n-form>

    <template #footer>
      <div class="login-footer">
        <span v-if="!authState.initialized && !authState.offline">首次使用？</span>
        <router-link v-if="!authState.initialized && !authState.offline" :to="{ name: 'setup' }">
          初始化管理员账号
        </router-link>
        <span v-else class="text-muted">
          账号信息保存在本机 SQLite，如忘记密码需重置数据库后重新初始化。
        </span>
      </div>
    </template>
  </auth-shell>
</template>

<style scoped>
.login-offline,
.login-error {
  margin-bottom: var(--sp-4);
  border-radius: var(--r-md);
}

.offline-text {
  margin-bottom: var(--sp-2);
  font-size: var(--fs-sm);
}

.input-icon {
  color: var(--c-text-muted);
}

.login-submit {
  margin-top: var(--sp-2);
}

.login-footer {
  display: flex;
  flex-wrap: wrap;
  gap: var(--sp-1);
  align-items: baseline;
}

.login-footer a {
  font-weight: 600;
}
</style>
