<script setup>
/**
 * 外部配置文件面板（配置来源 = EXTERNAL 时展示）。
 * 1) 配置文件路径输入 + 「选择」调起本机文件对话框（由后端弹窗）；
 * 2) 「上传」：把本机配置文件传到服务端（服务不在本机 / 无桌面会话时唯一可用），上传后自动回填并校验；
 * 3) 「校验配置」「查看文件内容」两个辅助动作；
 * 4) 校验结果就地展示：文件是否存在、配置摘要、非阻断提示。
 * 程序路径在系统设置里统一配置，本组件只关心配置文件。
 */
import { computed, ref } from "vue";
import AppIcon from "@/components/common/AppIcon.vue";
import { FsApi, ProfileApi, UploadApi } from "@/util/ApiUtils";

const props = defineProps({
  role: { type: String, required: true },
  /** 配置文件路径（v-model:config-path） */
  configPath: { type: String, default: "" },
  /** 档案 id：有值才能预览文件内容（需已保存） */
  profileId: { type: Number, default: null },
  /** 正在把文件内容解析/载入表单（按钮转圈） */
  converting: { type: Boolean, default: false },
});

const emit = defineEmits(["update:configPath", "error", "use-form"]);

const validating = ref(false);
const loadingPreview = ref(false);
const pickingConfig = ref(false);
const uploading = ref(false);
const uploadPercent = ref(0);
const fileInput = ref(null);
const validation = ref(null);
const filePreview = ref("");

/** 路径的父目录，作为文件对话框初始位置 */
function dirOf(path) {
  if (!path) {
    return "";
  }
  const index = Math.max(path.lastIndexOf("\\"), path.lastIndexOf("/"));
  return index > 0 ? path.slice(0, index) : "";
}

/** 选择配置文件：后端在本机弹出系统对话框 */
async function pickConfig() {
  pickingConfig.value = true;
  try {
    const result = await FsApi.pick(
      { kind: "config", initialDir: dirOf(props.configPath) },
      { silent: true }
    );
    if (result?.path) {
      emit("update:configPath", result.path);
    }
  } catch (error) {
    emit("error", error?.message || "调起文件选择框失败，请手动粘贴路径");
  } finally {
    pickingConfig.value = false;
  }
}

/** 打开浏览器文件选择框（上传配置文件） */
function openUploadPicker() {
  if (uploading.value) {
    return;
  }
  fileInput.value?.click();
}

/**
 * 上传配置文件：成功后把服务端路径回填到表单，并立即跑一次校验（用户直接看到文件是否正常）。
 * 上传服务会自动加序号避开同名覆盖，所以不需要前端担心改掉正在用的配置。
 */
async function handleUploadChange(event) {
  const file = event.target.files?.[0];
  event.target.value = "";
  if (!file) {
    return;
  }
  uploading.value = true;
  uploadPercent.value = 0;
  try {
    const result = await UploadApi.config(
      { role: props.role, file },
      { silent: true, onProgress: (value) => (uploadPercent.value = value) }
    );
    if (result?.path) {
      emit("update:configPath", result.path);
    }
    if (result?.warning) {
      emit("error", result.warning);
      return;
    }
    // 传路径入参：props 要等父组件回到下一帧才会更新，直接读 props 会校验到旧路径
    await handleValidate(result.path);
  } catch (error) {
    emit("error", error?.message || "上传配置文件失败");
  } finally {
    uploading.value = false;
    uploadPercent.value = 0;
  }
}

/** 校验配置文件：确认文件是否存在、能否解析出关键字段 */
/**
 * 校验配置文件：确认文件是否存在、能否解析出关键字段。
 * @param {string} [pathOverride] 显式指定要校验的路径（上传后立即校验时用，绕过 props 延迟）
 */
async function handleValidate(pathOverride) {
  const target = String(pathOverride || props.configPath || "").trim();
  if (!target) {
    emit("error", "请先填写配置文件路径");
    return;
  }
  validating.value = true;
  try {
    validation.value = await ProfileApi.inspectConfig(
      { role: props.role, configPath: target },
      { silent: true }
    );
  } catch (error) {
    emit("error", error?.message || "路径校验失败");
  } finally {
    validating.value = false;
  }
}

/** 读取当前文件内容（只读预览） */
async function handlePreviewFile() {
  if (!props.profileId) {
    emit("error", "保存后可预览本地配置文件内容");
    return;
  }
  loadingPreview.value = true;
  try {
    const result = await ProfileApi.preview(props.profileId, { silent: true });
    filePreview.value = result?.content || "";
  } catch (error) {
    emit("error", error?.message || "读取配置文件失败");
  } finally {
    loadingPreview.value = false;
  }
}

/** 摘要 → 短句 */
const summaryChips = computed(() => {
  const summary = validation.value?.summary || {};
  const chips = [];
  if (props.role === "frps") {
    if (summary.bindPort) chips.push(`bindPort ${summary.bindPort}`);
    if (summary.dashboardPort) chips.push(`dashboard ${summary.dashboardPort}`);
  } else {
    if (summary.serverAddr) chips.push(`${summary.serverAddr}:${summary.serverPort ?? "-"}`);
    if (Array.isArray(summary.proxies)) chips.push(`${summary.proxies.length} 个代理`);
  }
  if (summary.tokenConfigured) chips.push("已配置 token");
  return chips;
});
</script>

<template>
  <div class="external">
    <n-form-item label="配置文件路径">
      <div class="path-row">
        <n-input
          :value="configPath"
          placeholder="如 /opt/frp/frps.toml 或 D:\frp\frps.toml（toml / yaml / json 均可）"
          class="mono-input"
          @update:value="(value) => emit('update:configPath', value)"
        />
        <n-button secondary :loading="pickingConfig" @click="pickConfig">
          <template #icon><app-icon name="folder" :size="15" /></template>
          选择
        </n-button>
        <input ref="fileInput" type="file" class="hidden-input" @change="handleUploadChange" />
        <n-button secondary :loading="uploading" :disabled="uploading" @click="openUploadPicker">
          <template #icon><app-icon name="upload" :size="15" /></template>
          {{ uploading ? `上传中 ${uploadPercent}%` : "上传" }}
        </n-button>
      </div>
    </n-form-item>

    <div class="actions-row">
      <n-button size="small" secondary :loading="validating" @click="handleValidate">
        <template #icon><app-icon name="shield" :size="15" /></template>
        校验配置
      </n-button>
      <n-button size="small" quaternary :loading="loadingPreview" @click="handlePreviewFile">
        <template #icon><app-icon name="file" :size="15" /></template>
        查看文件内容
      </n-button>
      <!-- 外部文件本身只读：想用表单改就把它接管成表单配置（默认保存时写回这份文件，可在表单里取消） -->
      <n-button
        size="small"
        tertiary
        type="primary"
        :loading="converting"
        :disabled="!configPath?.trim() || converting"
        @click="emit('use-form')"
      >
        <template #icon><app-icon name="edit" :size="15" /></template>
        用表单编辑
      </n-button>
    </div>

    <n-alert
      v-if="validation"
      :type="validation.configExists ? 'success' : 'warning'"
      :bordered="false"
      class="alert"
    >
      <p class="check-line">
        <app-icon :name="validation.configExists ? 'check' : 'warning'" :size="14" />
        配置文件{{ validation.configExists ? "已找到" : "不存在" }}
      </p>
      <div v-if="summaryChips.length" class="chip-row">
        <span v-for="chip in summaryChips" :key="chip" class="mini-chip mono">{{ chip }}</span>
      </div>
      <ul v-if="validation.warnings?.length" class="warning-list">
        <li v-for="item in validation.warnings" :key="item">{{ item }}</li>
      </ul>
    </n-alert>

    <div v-if="filePreview" class="preview-block">
      <p class="preview-title">当前文件内容（只读）</p>
      <pre class="preview-code mono">{{ filePreview }}</pre>
    </div>
  </div>
</template>

<style scoped>
.path-row {
  display: flex;
  gap: var(--sp-2);
  width: 100%;
}

.path-row :deep(.n-input) {
  flex: 1 1 auto;
}

/* 隐藏原生 input，只借用它的文件选择框 */
.hidden-input {
  display: none;
}

.mono-input :deep(input) {
  font-family: var(--font-mono);
  font-size: var(--fs-sm);
}

.actions-row {
  display: flex;
  flex-wrap: wrap;
  gap: var(--sp-2);
  margin: calc(-1 * var(--sp-2)) 0 var(--sp-4);
}

.alert {
  margin: var(--sp-3) 0 var(--sp-4);
  border-radius: var(--r-md);
}

.check-line {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: var(--fs-sm);
  line-height: 1.8;
}

.chip-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: var(--sp-2);
}

.mini-chip {
  padding: 2px 8px;
  border-radius: var(--r-pill);
  background: rgba(255, 255, 255, 0.7);
  border: 1px solid var(--c-border);
  font-size: 11px;
  color: var(--c-text-secondary);
}

.warning-list {
  padding-left: var(--sp-3);
  list-style: disc;
  font-size: var(--fs-xs);
  line-height: 1.7;
}

.preview-block {
  margin-bottom: var(--sp-4);
}

.preview-title {
  margin-bottom: var(--sp-1);
  font-size: var(--fs-xs);
  font-weight: 600;
  letter-spacing: 0.06em;
  color: var(--c-text-muted);
  text-transform: uppercase;
}

.preview-code {
  max-height: 220px;
  margin: 0;
  padding: var(--sp-3);
  overflow: auto;
  border-radius: var(--r-sm);
  background: var(--c-brand-900);
  color: #d9e6ec;
  font-family: var(--font-mono);
  font-size: 12px;
  line-height: 1.65;
  white-space: pre;
}
</style>
