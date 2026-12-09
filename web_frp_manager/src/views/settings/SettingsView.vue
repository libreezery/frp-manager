<script setup>
/**
 * 系统设置页。
 * 1) 数据存放位置：根目录（数据库 + 上传程序 + 配置都在其下）+ 更换入口；
 * 2) 可执行程序：frps / frpc 程序路径（全局唯一），三种配置方式：
 *    手动填路径 / 调起本机文件对话框选择 / 直接上传文件（跨平台，无桌面会话也能用）；
 * 3) 存储位置：数据库、托管配置、配置库、上传目录（只读，可复制）；
 * 4) 账号：只放一个「账号设置」按钮，昵称 / 用户名 / 改密都收进弹窗。
 * 程序路径 frps / frpc 都没配时，进入管理台会弹窗提醒并引导到这里；只配一个角色即可正常使用。
 *
 * —— 分区索引 ——
 * 状态与推导 —— 约 26-77 —— model / platform / exists / avatarInitial / storageRows
 * 动作       —— 约 79-162 —— 初始化 / dirOf / pickExe / handleUploaded / handleRootApplied / handleSave / copyValue
 * 模板       —— 约 165-360 —— 数据存放位置 / 程序卡片（路径 / 选择 / 上传 / 平台标签） / 存储位置 / 账号入口
 * 样式       —— 约 363-553
 */
import { computed, onMounted, reactive, ref } from "vue";
import AppIcon from "@/components/common/AppIcon.vue";
import { FsApi } from "@/util/ApiUtils";
import { currentDisplayName } from "@/util/authStore";
import { notifySuccess, notifyWarning } from "@/util/notify";
import { ensureSettings, saveExecutablePaths, settingsState } from "@/util/settingsStore";
import AccountSettingsModal from "./components/AccountSettingsModal.vue";
import ExecutableUploadButton from "./components/ExecutableUploadButton.vue";
import StorageRootSetupModal from "@/components/common/StorageRootSetupModal.vue";

const model = reactive({ frpsExePath: "", frpcExePath: "" });
const accountModalVisible = ref(false);
const rootModalVisible = ref(false);
const saving = ref(false);
const picking = ref("");
const errorMessage = ref("");
const copiedKey = ref("");

/** 保存后的存在性标识（以服务端返回为准） */
const exists = computed(() => ({
  frps: Boolean(settingsState.data?.frpsExeExists),
  frpc: Boolean(settingsState.data?.frpcExeExists),
}));

/**
 * 当前运行平台信息（由后端给出，因为后端跑在真正运行 frp 的那台机器上）：
 * 用于展示「当前系统」并决定路径占位符（Windows 带 .exe，Linux 无后缀）。
 */
const platform = computed(() => {
  const data = settingsState.data || {};
  const isWindows = data.exeSuffix === ".exe";
  return {
    osLabel: data.osLabel || "当前系统",
    arch: data.arch || "",
    osArchKey: data.osArchKey || "",
    isWindows,
    placeholder: (role) =>
      isWindows ? `如 D:\\frp\\${role}.exe` : `如 /opt/frp/${role}`,
  };
});

/** 头像首字母（昵称优先） */
const avatarInitial = computed(() => (currentDisplayName.value || "?").slice(0, 1).toUpperCase());

const storageRows = computed(() => {
  const data = settingsState.data || {};
  return [
    { key: "db", label: "数据库文件", value: data.dbFile, icon: "file" },
    { key: "config", label: "托管配置目录", value: data.configDir, icon: "folder" },
    { key: "library", label: "配置库目录", value: data.libraryDir, icon: "folder" },
    { key: "bin", label: "上传程序目录", value: data.binDir, icon: "terminal" },
    { key: "upload", label: "上传配置目录", value: data.configUploadDir, icon: "file" },
  ];
});

/** 首次进入拉取设置并回填表单 */
onMounted(async () => {
  const data = await ensureSettings();
  model.frpsExePath = data?.frpsExePath || "";
  model.frpcExePath = data?.frpcExePath || "";
});

/** 取路径父目录，作为文件对话框初始位置 */
function dirOf(path) {
  if (!path) {
    return "";
  }
  const index = Math.max(path.lastIndexOf("\\"), path.lastIndexOf("/"));
  return index > 0 ? path.slice(0, index) : "";
}

/** 选择程序文件：后端在本机弹窗 */
async function pickExe(which) {
  picking.value = which;
  errorMessage.value = "";
  try {
    const result = await FsApi.pick({ kind: "exe", initialDir: dirOf(model[which]) }, { silent: true });
    if (result?.path) {
      model[which] = result.path;
    }
  } catch (error) {
    errorMessage.value = error?.message || "调起文件选择框失败，请手动粘贴路径";
  } finally {
    picking.value = "";
  }
}

/**
 * 上传完成：后端已把该文件登记为程序路径，这里只做回填表单 + 刷新设置 + 提示。
 * 平台不匹配时用 warning 提示但不阻断（允许提前上传给另一台机器用）。
 */
async function handleUploaded(which, result) {
  errorMessage.value = "";
  if (result?.path) {
    model[which] = result.path;
  }
  const data = await ensureSettings({ force: true });
  model.frpsExePath = data?.frpsExePath || model.frpsExePath;
  model.frpcExePath = data?.frpcExePath || model.frpcExePath;
  if (result?.warning) {
    notifyWarning(result.warning);
  } else {
    notifySuccess(`已上传 ${result?.formatLabel || "程序"}（${result?.sizeText || ""}），并登记为当前程序`);
  }
}

/** 更换根目录后的提示（真正生效要重启，数据库路径启动时就绑定了） */
function handleRootApplied(result) {
  if (result?.restartRequired) {
    notifyWarning("存储位置已切换，重启管理台服务后生效");
  } else {
    notifySuccess(result?.message || "存储位置已更新");
  }
}

/** 保存程序路径 */
async function handleSave() {
  saving.value = true;
  errorMessage.value = "";
  try {
    await saveExecutablePaths({
      frpsExePath: model.frpsExePath.trim(),
      frpcExePath: model.frpcExePath.trim(),
    });
    notifySuccess("设置已保存");
  } catch (error) {
    errorMessage.value = error?.message || "保存失败";
  } finally {
    saving.value = false;
  }
}

/** 复制只读路径 */
async function copyValue(key, value) {
  if (!value) {
    return;
  }
  try {
    await navigator.clipboard.writeText(value);
    copiedKey.value = key;
    window.setTimeout(() => {
      copiedKey.value = "";
    }, 1600);
  } catch {
    errorMessage.value = "复制失败，请手动选中复制";
  }
}
</script>

<template>
  <div class="settings">
    <header class="settings__head">
      <div>
        <h1 class="page-title">系统设置</h1>
        <p class="page-subtitle">
          这里配置的是「运行程序」，全局唯一；服务端/客户端页只管理各自的配置文件。
        </p>
      </div>
      <n-button type="primary" strong :loading="saving" @click="handleSave">
        <template #icon><app-icon name="check" :size="16" /></template>
        保存设置
      </n-button>
    </header>

    <n-alert v-if="errorMessage" type="error" :bordered="false" class="settings__alert">
      {{ errorMessage }}
    </n-alert>

    <n-alert
      v-if="settingsState.ready && !settingsState.data?.executableReady"
      type="warning"
      :bordered="false"
      class="settings__alert"
    >
      <template #header>还没有配置任何运行程序</template>
      <p class="alert-text">
        frps 与 frpc 至少配一个就能管理对应角色的配置（只跑客户端就只配 frpc）。
        路径可点「选择」直接挑文件，或将程序文件直接「上传」。
      </p>
    </n-alert>

    <!-- ==================== 可执行程序 ==================== -->
    <section class="card">
      <header class="card__head">
        <span class="card__icon"><app-icon name="terminal" :size="17" /></span>
        <div>
          <h2>可执行程序</h2>
          <p>对应角色在运行时会使用这里的程序，配置档案只切换配置文件。</p>
        </div>
        <n-tag
          class="platform-chip"
          size="small"
          round
          :bordered="false"
          :title="`程序需为 ${platform.osArchKey} 版本（可在 frp 官方发行包中选对应平台）`"
        >
          {{ platform.osLabel }}<template v-if="platform.arch"> · {{ platform.arch }}</template>
        </n-tag>
      </header>

      <div class="field">
        <div class="field__label">
          <span>frps 服务端程序</span>
          <n-tag v-if="exists.frps" size="small" round :bordered="false" type="success">文件已找到</n-tag>
          <n-tag v-else-if="settingsState.data?.frpsExePath" size="small" round :bordered="false" type="warning">
            文件不存在
          </n-tag>
          <n-tag v-else size="small" round :bordered="false">未配置</n-tag>
        </div>
        <div class="field__row">
          <n-input
            v-model:value="model.frpsExePath"
            :placeholder="platform.placeholder('frps')"
            class="mono-input"
          />
          <n-button secondary :loading="picking === 'frpsExePath'" @click="pickExe('frpsExePath')">
            <template #icon><app-icon name="folder" :size="15" /></template>
            选择
          </n-button>
          <executable-upload-button
            role="frps"
            @uploaded="(result) => handleUploaded('frpsExePath', result)"
            @error="(message) => (errorMessage = message)"
          />
        </div>
      </div>

      <div class="field">
        <div class="field__label">
          <span>frpc 客户端程序</span>
          <n-tag v-if="exists.frpc" size="small" round :bordered="false" type="success">文件已找到</n-tag>
          <n-tag v-else-if="settingsState.data?.frpcExePath" size="small" round :bordered="false" type="warning">
            文件不存在
          </n-tag>
          <n-tag v-else size="small" round :bordered="false">未配置</n-tag>
        </div>
        <div class="field__row">
          <n-input
            v-model:value="model.frpcExePath"
            :placeholder="platform.placeholder('frpc')"
            class="mono-input"
          />
          <n-button secondary :loading="picking === 'frpcExePath'" @click="pickExe('frpcExePath')">
            <template #icon><app-icon name="folder" :size="15" /></template>
            选择
          </n-button>
          <executable-upload-button
            role="frpc"
            @uploaded="(result) => handleUploaded('frpcExePath', result)"
            @error="(message) => (errorMessage = message)"
          />
        </div>
      </div>

      <p class="card__note">
        <app-icon name="info" :size="13" />
        「选择」会在部署本服务的这台电脑上弹系统对话框；没有桌面会话（如 Linux 服务器）时用「上传」，
        文件会存到上传程序目录并自动登记为程序路径，单个文件上限 {{ settingsState.data?.exeUploadMaxMb || 200 }} MB。
      </p>
    </section>

    <!-- ==================== 数据存放位置 ==================== -->
    <section class="card">
      <header class="card__head">
        <span class="card__icon"><app-icon name="folder" :size="17" /></span>
        <div>
          <h2>数据存放位置</h2>
          <p>数据库、上传的程序与配置文件都在这个根目录下；备份或迁移只需拷走整个目录。</p>
        </div>
      </header>

      <n-alert v-if="settingsState.data?.pendingRootDir" type="warning" :bordered="false" class="settings__alert">
        <template #header>存储位置已切换，等待重启</template>
        新位置：<span class="mono">{{ settingsState.data.pendingRootDir }}</span>；
        重启管理台服务后生效，当前仍在读写旧位置。
      </n-alert>

      <div class="storage-row">
        <span class="storage-row__label">
          <app-icon name="folder" :size="14" />
          根目录
        </span>
        <span class="storage-row__path mono" :title="settingsState.data?.rootDir">
          {{ settingsState.data?.rootDir || "—" }}
        </span>
        <n-tag size="small" round :bordered="false">{{ settingsState.data?.rootSourceLabel || "默认位置" }}</n-tag>
        <n-button
          size="tiny"
          quaternary
          :disabled="settingsState.data?.rootSwitchable === false"
          @click="rootModalVisible = true"
        >
          更换
        </n-button>
      </div>

      <p class="card__note">
        <app-icon name="info" :size="13" />
        更换目录后会把现有数据复制过去（旧目录保留），需要重启服务才真正切换。
      </p>
    </section>

    <!-- ==================== 存储位置 ==================== -->
    <section class="card">
      <header class="card__head">
        <span class="card__icon"><app-icon name="server" :size="17" /></span>
        <div>
          <h2>存储位置</h2>
          <p>数据库与配置文件的落盘位置，只读展示，方便备份与排障。</p>
        </div>
      </header>

      <div v-for="row in storageRows" :key="row.key" class="storage-row">
        <span class="storage-row__label">
          <app-icon :name="row.icon" :size="14" />
          {{ row.label }}
        </span>
        <span class="storage-row__path mono" :title="row.value">{{ row.value || "—" }}</span>
        <n-button size="tiny" quaternary :disabled="!row.value" @click="copyValue(row.key, row.value)">
          {{ copiedKey === row.key ? "已复制" : "复制" }}
        </n-button>
      </div>
    </section>

    <!-- ==================== 账号 ==================== -->
    <section class="card account-row">
      <span class="account-row__avatar">{{ avatarInitial }}</span>
      <div class="account-row__meta">
        <p class="account-row__name">{{ currentDisplayName }}</p>
        <p class="account-row__sub">管理员账号 · 昵称、用户名与密码都在弹窗里修改</p>
      </div>
      <n-button secondary @click="accountModalVisible = true">
        <template #icon><app-icon name="settings" :size="15" /></template>
        账号设置
      </n-button>
    </section>

    <storage-root-setup-modal
      v-model:show="rootModalVisible"
      mode="settings"
      @applied="handleRootApplied"
    />

    <account-settings-modal v-model:show="accountModalVisible" />
  </div>
</template>

<style scoped>
.settings {
  display: flex;
  flex-direction: column;
  gap: var(--sp-5);
}

.settings__head {
  display: flex;
  flex-wrap: wrap;
  gap: var(--sp-3);
  align-items: flex-end;
  justify-content: space-between;
}

.settings__alert {
  border-radius: var(--r-md);
}

.alert-text {
  font-size: var(--fs-sm);
}

/* ==================== 卡片 ==================== */
.card {
  padding: var(--sp-5);
  border-radius: var(--r-lg);
  background: var(--c-surface);
  border: 1px solid var(--c-border);
  box-shadow: var(--shadow-sm);
}

.card__head {
  display: flex;
  align-items: flex-start;
  gap: var(--sp-3);
  margin-bottom: var(--sp-5);
}

.card__icon {
  display: grid;
  place-items: center;
  width: 32px;
  height: 32px;
  border-radius: var(--r-sm);
  background: var(--c-brand-050);
  color: var(--c-brand-600);
  flex: 0 0 auto;
}

.card__head h2 {
  font-size: var(--fs-md);
  font-weight: 650;
  letter-spacing: -0.01em;
  color: var(--c-ink-900);
}

.card__head p {
  margin-top: 1px;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

/* 平台标识靠右，让用户一眼看到「程序要在哪个系统上跑」 */
.platform-chip {
  margin-left: auto;
  flex: 0 0 auto;
}

.card__note {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: var(--sp-4);
  padding-top: var(--sp-3);
  border-top: 1px dashed var(--c-border);
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

/* ==================== 字段 ==================== */
.field + .field {
  margin-top: var(--sp-4);
}

.field__label {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
  margin-bottom: var(--sp-2);
  font-size: var(--fs-sm);
  font-weight: 500;
  color: var(--c-text);
}

.field__row {
  display: flex;
  gap: var(--sp-2);
}

.field__row :deep(.n-input) {
  flex: 1 1 auto;
}

.mono-input :deep(input) {
  font-family: var(--font-mono);
  font-size: var(--fs-sm);
}

/* ==================== 存储位置 ==================== */
.storage-row {
  display: flex;
  align-items: center;
  gap: var(--sp-3);
  padding: var(--sp-2) var(--sp-3);
  border-radius: var(--r-sm);
  background: var(--c-surface-soft);
  border: 1px solid var(--c-border);
}

.storage-row + .storage-row {
  margin-top: var(--sp-2);
}

.storage-row__label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex: 0 0 132px;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

.storage-row__path {
  flex: 1 1 auto;
  min-width: 0;
  font-size: var(--fs-xs);
  color: var(--c-brand-700);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* ==================== 账号入口 ==================== */
.account-row {
  display: flex;
  align-items: center;
  gap: var(--sp-3);
  padding: var(--sp-4) var(--sp-5);
}

.account-row__avatar {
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

.account-row__meta {
  min-width: 0;
  flex: 1 1 auto;
}

.account-row__name {
  font-size: var(--fs-md);
  font-weight: 650;
  color: var(--c-ink-900);
  line-height: 1.3;
}

.account-row__sub {
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

@media (max-width: 720px) {
  .storage-row {
    flex-wrap: wrap;
  }

  .storage-row__label {
    flex: 0 0 auto;
  }
}
</style>
