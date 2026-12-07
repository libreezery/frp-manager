<script setup>
/**
 * 账号设置弹窗（系统设置页只留一个入口按钮）。
 * 1) 资料：昵称（界面展示）与登录用户名，保存后页面立即生效；
 * 2) 安全：修改密码（当前密码 + 新密码 + 确认），成功后其它设备会话失效；
 * 3) 只读信息：账号 ID、创建时间、最近登录。
 * 两段各自有保存按钮，互不干扰，避免「只改昵称却要先输密码」。
 *
 * —— 分区索引 ——
 * 状态与推导 —— 约 16-40 —— profile / password / saving / user / avatarInitial
 * 动作       —— 约 42-108 —— 打开回填 / syncProfile / 保存资料 / 改密码 / close
 * 模板       —— 约 110-258 —— 头部账号 / 基本资料 / 修改密码 / 只读信息
 * 样式       —— 约 259-408
 */
import { computed, reactive, ref, watch } from "vue";
import AppIcon from "@/components/common/AppIcon.vue";
import { authState, changePassword, updateAccount } from "@/util/authStore";
import { notifySuccess } from "@/util/notify";

const props = defineProps({
  show: { type: Boolean, default: false },
});

const emit = defineEmits(["update:show"]);

const profile = reactive({ displayName: "", username: "" });
const password = reactive({ currentPassword: "", newPassword: "", confirmPassword: "" });

const savingProfile = ref(false);
const savingPassword = ref(false);
const profileError = ref("");
const passwordError = ref("");

const user = computed(() => authState.user || {});

const avatarInitial = computed(() => {
  const text = user.value.displayName || user.value.username || "?";
  return text.slice(0, 1).toUpperCase();
});

/** 打开弹窗时同步当前资料并清空错误与密码输入 */
watch(
  () => props.show,
  (visible) => {
    if (!visible) {
      return;
    }
    profileError.value = "";
    passwordError.value = "";
    password.currentPassword = "";
    password.newPassword = "";
    password.confirmPassword = "";
    syncProfile();
  },
  { immediate: true }
);

/** 表单回填当前用户资料 */
function syncProfile() {
  profile.displayName = user.value.displayName || "";
  profile.username = user.value.username || "";
}

/** 保存昵称与用户名 */
async function handleSaveProfile() {
  profileError.value = "";
  savingProfile.value = true;
  try {
    await updateAccount({
      username: profile.username.trim(),
      displayName: profile.displayName.trim(),
    });
    syncProfile();
    notifySuccess("账号资料已更新");
  } catch (error) {
    profileError.value = error?.message || "保存失败";
  } finally {
    savingProfile.value = false;
  }
}

/** 修改密码：前端先做一致性校验，后端再校验当前密码与强度 */
async function handleChangePassword() {
  passwordError.value = "";
  if (!password.currentPassword || !password.newPassword) {
    passwordError.value = "请填写当前密码与新密码";
    return;
  }
  if (password.newPassword !== password.confirmPassword) {
    passwordError.value = "两次输入的新密码不一致";
    return;
  }
  savingPassword.value = true;
  try {
    await changePassword({
      currentPassword: password.currentPassword,
      newPassword: password.newPassword,
    });
    password.currentPassword = "";
    password.newPassword = "";
    password.confirmPassword = "";
    notifySuccess("密码已修改，其它设备已下线");
  } catch (error) {
    passwordError.value = error?.message || "修改密码失败";
  } finally {
    savingPassword.value = false;
  }
}

/** 关闭弹窗 */
function close() {
  emit("update:show", false);
}
</script>

<template>
  <n-modal
    :show="show"
    preset="card"
    :style="{ width: '640px', maxWidth: '96vw' }"
    title="账号设置"
    :bordered="false"
    @update:show="(value) => emit('update:show', value)"
  >
    <!-- ==================== 头部：当前账号 ==================== -->
    <div class="who">
      <span class="who__avatar">{{ avatarInitial }}</span>
      <div class="who__meta">
        <p class="who__name">{{ user.displayName || user.username || "—" }}</p>
        <p class="who__sub">
          登录名 <span class="mono">{{ user.username || "—" }}</span>
        </p>
      </div>
      <n-tag size="small" round :bordered="false" type="info">管理员</n-tag>
    </div>

    <!-- ==================== 资料 ==================== -->
    <section class="block">
      <h3 class="block__title">
        <app-icon name="user" :size="15" />
        基本资料
      </h3>

      <div class="fields">
        <div class="field">
          <label class="field__label" for="display-name">昵称（界面显示）</label>
          <n-input
            id="display-name"
            v-model:value="profile.displayName"
            placeholder="留空则与用户名一致"
            maxlength="32"
            show-count
          />
        </div>
        <div class="field">
          <label class="field__label" for="username">登录用户名</label>
          <n-input
            id="username"
            v-model:value="profile.username"
            placeholder="3-32 位字母、数字或下划线"
            maxlength="32"
          />
        </div>
      </div>

      <n-alert v-if="profileError" type="error" :bordered="false" class="alert">
        {{ profileError }}
      </n-alert>

      <div class="row-actions">
        <span class="hint">
          <app-icon name="info" :size="13" />
          改用户名后，下次登录需使用新用户名。
        </span>
        <n-button size="small" type="primary" secondary :loading="savingProfile" @click="handleSaveProfile">
          保存资料
        </n-button>
      </div>
    </section>

    <div class="divider" />

    <!-- ==================== 密码 ==================== -->
    <section class="block">
      <h3 class="block__title">
        <app-icon name="lock" :size="15" />
        修改密码
      </h3>

      <div class="fields fields--password">
        <div class="field">
          <label class="field__label" for="current-password">当前密码</label>
          <n-input
            id="current-password"
            v-model:value="password.currentPassword"
            type="password"
            show-password-on="click"
            autocomplete="current-password"
            placeholder="用于确认是本人操作"
          />
        </div>
        <div class="field">
          <label class="field__label" for="new-password">新密码</label>
          <n-input
            id="new-password"
            v-model:value="password.newPassword"
            type="password"
            show-password-on="click"
            autocomplete="new-password"
            placeholder="至少 8 位，含字母和数字"
          />
        </div>
        <div class="field">
          <label class="field__label" for="confirm-password">确认新密码</label>
          <n-input
            id="confirm-password"
            v-model:value="password.confirmPassword"
            type="password"
            show-password-on="click"
            autocomplete="new-password"
            placeholder="再输入一次新密码"
          />
        </div>
      </div>

      <n-alert v-if="passwordError" type="error" :bordered="false" class="alert">
        {{ passwordError }}
      </n-alert>

      <div class="row-actions">
        <span class="hint">
          <app-icon name="shield" :size="13" />
          改密后其它设备会被注销，当前页面保持登录。
        </span>
        <n-button size="small" type="primary" :loading="savingPassword" @click="handleChangePassword">
          修改密码
        </n-button>
      </div>
    </section>

    <!-- ==================== 只读信息 ==================== -->
    <div class="meta-grid">
      <div class="meta-item">
        <span class="meta-item__label">账号 ID</span>
        <span class="meta-item__value mono">{{ user.id || "—" }}</span>
      </div>
      <div class="meta-item">
        <span class="meta-item__label">创建时间</span>
        <span class="meta-item__value">{{ user.createdAt || "—" }}</span>
      </div>
      <div class="meta-item">
        <span class="meta-item__label">最近登录</span>
        <span class="meta-item__value">{{ user.lastLoginAt || "—" }}</span>
      </div>
    </div>

    <template #footer>
      <div class="footer">
        <n-button quaternary @click="close">关闭</n-button>
      </div>
    </template>
  </n-modal>
</template>

<style scoped>
/* ==================== 头部 ==================== */
.who {
  display: flex;
  align-items: center;
  gap: var(--sp-3);
  padding: var(--sp-3) var(--sp-4);
  border-radius: var(--r-md);
  background: var(--c-surface-soft);
  border: 1px solid var(--c-border);
}

.who__avatar {
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  border-radius: var(--r-sm);
  background: var(--g-brand-soft);
  color: #ffffff;
  font-size: var(--fs-md);
  font-weight: 700;
  flex: 0 0 auto;
}

.who__meta {
  min-width: 0;
  flex: 1 1 auto;
}

.who__name {
  font-size: var(--fs-md);
  font-weight: 650;
  color: var(--c-ink-900);
  line-height: 1.3;
}

.who__sub {
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

/* ==================== 区块 ==================== */
.block {
  margin-top: var(--sp-4);
}

.block__title {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: var(--sp-3);
  font-size: var(--fs-sm);
  font-weight: 600;
  color: var(--c-text);
}

.fields {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--sp-3) var(--sp-4);
}

.fields--password {
  grid-template-columns: repeat(3, minmax(0, 1fr));
}

.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.field__label {
  font-size: var(--fs-xs);
  color: var(--c-text-secondary);
}

.alert {
  margin-top: var(--sp-3);
  border-radius: var(--r-md);
}

.row-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--sp-2);
  align-items: center;
  justify-content: space-between;
  margin-top: var(--sp-3);
}

.hint {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

.divider {
  height: 1px;
  margin: var(--sp-4) 0 0;
  background: var(--c-divider);
}

/* ==================== 只读信息 ==================== */
.meta-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--sp-3);
  margin-top: var(--sp-4);
  padding-top: var(--sp-4);
  border-top: 1px solid var(--c-divider);
}

.meta-item {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: var(--sp-2) var(--sp-3);
  border-radius: var(--r-sm);
  background: var(--c-surface-soft);
  border: 1px solid var(--c-border);
}

.meta-item__label {
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

.meta-item__value {
  font-size: var(--fs-sm);
  font-weight: 600;
  color: var(--c-ink-900);
}

.footer {
  display: flex;
  justify-content: flex-end;
}

@media (max-width: 720px) {
  .fields,
  .fields--password,
  .meta-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
