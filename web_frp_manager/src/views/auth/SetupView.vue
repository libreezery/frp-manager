<script setup>
/**
 * 首次初始化页：创建唯一的管理员账号。
 * 1) 用户名 3-32 位字母/数字/下划线；2) 密码 ≥8 位且含字母与数字；
 * 3) 实时显示强度条，提交前校验两次输入一致；
 * 4) 成功后后端直接返回 token，省去再登录一次。
 */
import { computed, reactive, ref } from "vue";
import { useRouter } from "vue-router";
import AppIcon from "@/components/common/AppIcon.vue";
import { notifySuccess } from "@/util/notify";
import { setupAccount } from "@/util/authStore";
import AuthShell from "./AuthShell.vue";

const router = useRouter();
const formRef = ref(null);
const loading = ref(false);
const errorMessage = ref("");

const model = reactive({ username: "admin", displayName: "", password: "", confirm: "" });

const rules = {
  username: [
    { required: true, message: "请输入用户名", trigger: ["input", "blur"] },
    {
      validator: (_rule, value) =>
        /^[a-zA-Z0-9_]{3,32}$/.test(value || "") || new Error("3-32 位，只能用字母、数字、下划线"),
      trigger: ["input", "blur"],
    },
  ],
  password: [
    { required: true, message: "请设置密码", trigger: ["input", "blur"] },
    {
      validator: (_rule, value) => {
        const text = value || "";
        if (text.length < 8) {
          return new Error("密码至少 8 位");
        }
        if (!/[a-zA-Z]/.test(text) || !/\d/.test(text)) {
          return new Error("密码需同时包含字母和数字");
        }
        return true;
      },
      trigger: ["input", "blur"],
    },
  ],
  confirm: [
    { required: true, message: "请再输入一次密码", trigger: ["input", "blur"] },
    {
      validator: (_rule, value) => value === model.password || new Error("两次输入的密码不一致"),
      trigger: ["input", "blur"],
    },
  ],
};

// 强度：长度达标 / 有字母+数字 / 长度≥12 且有特殊字符，各记 1 分
const strength = computed(() => {
  const text = model.password || "";
  let score = 0;
  if (text.length >= 8) score += 1;
  if (/[a-zA-Z]/.test(text) && /\d/.test(text)) score += 1;
  if (text.length >= 12 && /[^a-zA-Z0-9]/.test(text)) score += 1;
  return score;
});

const strengthText = computed(() => ["待输入", "较弱", "适中", "较强"][strength.value]);
const strengthClass = computed(() => ["is-idle", "is-weak", "is-fair", "is-strong"][strength.value]);

/** 提交初始化：校验 → 建账号 → 自动登录进主页，失败就地提示 */
async function handleSubmit() {
  errorMessage.value = "";
  try {
    await formRef.value?.validate();
  } catch {
    return;
  }
  loading.value = true;
  try {
    await setupAccount(model.username.trim(), model.password, model.displayName.trim());
    notifySuccess("账号已创建，正在进入管理台");
    router.replace({ name: "dashboard" });
  } catch (error) {
    errorMessage.value = error?.message || "初始化失败，请重试";
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <auth-shell
    eyebrow="FIRST RUN SETUP"
    title="初始化管理员账号"
    subtitle="这是本机第一次启动，先创建一个只属于你的管理账号"
  >
    <n-alert type="info" :bordered="false" class="setup-notice">
      <template #icon><app-icon name="shield" :size="18" /></template>
      密码经 PBKDF2 加盐哈希后存入本机 SQLite，不可逆、不可找回；请自行妥善记录。
    </n-alert>

    <n-form ref="formRef" :model="model" :rules="rules" label-placement="top" size="large" @keyup.enter="handleSubmit">
      <n-form-item label="用户名" path="username">
        <n-input v-model:value="model.username" placeholder="3-32 位字母、数字或下划线" autocomplete="username">
          <template #prefix><app-icon name="user" :size="16" class="input-icon" /></template>
        </n-input>
      </n-form-item>

      <n-form-item label="昵称（可选，用于界面显示）" path="displayName">
        <n-input v-model:value="model.displayName" placeholder="留空则与用户名一致" maxlength="32">
          <template #prefix><app-icon name="sparkle" :size="16" class="input-icon" /></template>
        </n-input>
      </n-form-item>

      <n-form-item label="密码" path="password">
        <n-input
          v-model:value="model.password"
          type="password"
          show-password-on="click"
          placeholder="至少 8 位，含字母和数字"
          autocomplete="new-password"
        >
          <template #prefix><app-icon name="lock" :size="16" class="input-icon" /></template>
        </n-input>
      </n-form-item>

      <div v-if="model.password" class="strength" :class="strengthClass">
        <div class="strength__bars">
          <span v-for="i in 3" :key="i" :class="{ on: strength >= i }" />
        </div>
        <span class="strength__text">密码强度：{{ strengthText }}</span>
      </div>

      <n-form-item label="确认密码" path="confirm">
        <n-input
          v-model:value="model.confirm"
          type="password"
          show-password-on="click"
          placeholder="再次输入密码"
          autocomplete="new-password"
        >
          <template #prefix><app-icon name="lock" :size="16" class="input-icon" /></template>
        </n-input>
      </n-form-item>

      <n-alert v-if="errorMessage" type="error" :bordered="false" class="setup-error">
        {{ errorMessage }}
      </n-alert>

      <n-button type="primary" size="large" block strong :loading="loading" @click="handleSubmit">
        创建账号并进入
      </n-button>
    </n-form>

    <template #footer>
      初始化完成后，如需更换账号，需删除数据库文件
      <code>data/frp-manager.db</code> 重新启动。
    </template>
  </auth-shell>
</template>

<style scoped>
.setup-notice {
  margin-bottom: var(--sp-5);
  border-radius: var(--r-md);
}

.setup-error {
  margin-bottom: var(--sp-3);
  border-radius: var(--r-md);
}

.input-icon {
  color: var(--c-text-muted);
}

.strength {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
  margin: calc(-1 * var(--sp-2)) 0 var(--sp-4);
}

.strength__bars {
  display: flex;
  gap: 4px;
  flex: 0 0 auto;
}

.strength__bars span {
  width: 34px;
  height: 4px;
  border-radius: var(--r-pill);
  background: var(--c-divider);
  transition: background 0.2s ease;
}

.strength__text {
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

.strength.is-weak .strength__bars span.on {
  background: var(--c-danger);
}

.strength.is-fair .strength__bars span.on {
  background: var(--c-warning);
}

.strength.is-strong .strength__bars span.on {
  background: var(--c-success);
}

code {
  padding: 1px 5px;
  border-radius: var(--r-xs);
  background: var(--c-bg-sunken);
  color: var(--c-brand-700);
  font-size: 12px;
}
</style>
