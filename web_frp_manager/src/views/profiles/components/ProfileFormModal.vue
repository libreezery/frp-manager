<script setup>
/**
 * 配置档案表单弹窗（新增 / 编辑共用）。
 *
 * 两种配置来源：
 * - 使用本地配置文件（EXTERNAL）：由 ExternalConfigPanel 负责路径、选择、上传、校验、预览；
 * - 表单配置（GENERATE）     ：ConfigGeneratorModal 用表单**新增与编辑**配置，写完回填只读预览，可存入配置库复用。
 *
 * 统一约定：GENERATE 按 MANAGED 入库（JSON 存库）；默认写管理台托管目录，
 * 若档案原本是本地文件（「用表单编辑」接管而来），可打开「保存时写回原文件」——
 * 后端按原格式（toml/json）覆盖那份文件（覆盖前自动备份），这样用 docker 等方式
 * 自己启动 frp 的场景下，表单里的修改也真正生效。库里旧档案的 configMode 仍可能是 MANAGED，编辑时一律按「表单生成」展示。
 *
 * —— 分区索引 ——
 * 状态与推导 —— 约 30-95 —— formRef/editorRef、model、isManaged/libraryOptions
 * 初始化       —— 约 96-130 —— watch(show) 回灌表单 + 加载配置库
 * 文件与生成器 —— 约 132-235 —— pickExe / openGenerator / applyGenerated / loadLibrary / applyLibraryItem / deleteLibraryItem
 * 保存         —— 约 237-290 —— handleSubmit / handleEditorError
 * 模板         —— 约 292-430 —— 基本信息 / 来源切换（本地文件或表单生成） / 外部面板 / 摘要展示 + 生成器条
 * 样式         —— 约 431-520
 */
import { computed, reactive, ref, watch } from "vue";
import { useDialog } from "naive-ui";
import AppIcon from "@/components/common/AppIcon.vue";
import { ConfigLibraryApi, ProfileApi } from "@/util/ApiUtils";
import { notifySuccess } from "@/util/notify";
import ConfigGeneratorModal from "./ConfigGeneratorModal.vue";
import ExternalConfigPanel from "./ExternalConfigPanel.vue";
import ManagedConfigEditor from "./ManagedConfigEditor.vue";

const props = defineProps({
  show: { type: Boolean, default: false },
  role: { type: String, required: true },
  /** 传入则为编辑模式 */
  profile: { type: Object, default: null },
});

const emit = defineEmits(["update:show", "saved"]);

const formRef = ref(null);
const editorRef = ref(null);
const dialog = useDialog();

const saving = ref(false);
/** 「用表单编辑」解析外部配置时的加载态 */
const usingForm = ref(false);
const errorMessage = ref("");

// 表单生成器与配置库
const generatorVisible = ref(false);
const libraryItems = ref([]);
const libraryFile = ref(null);
const loadingLibrary = ref(false);

const model = reactive({
  name: "",
  configPath: "",
  configMode: "EXTERNAL",
  /** 表单配置是否写回 configPath 指向的那份原文件（而不是写管理台托管目录） */
  writeBack: false,
  /**
   * 是否允许开启写回：只有「来自本地文件的表单配置」才有意义。
   * 原生表单配置（无外部文件）与老的托管档案都不显示这个开关，避免把管理台自己的
   * configs/role-id.json 当成用户文件去覆盖。
   */
  writeBackAvailable: false,
  /** 自启：管理台启动时自动运行 + 后台心跳守护（用户手动停止后本次不再拉起） */
  autoStart: false,
  remark: "",
  configText: "",
});

const rules = {
  name: [{ required: true, message: "请填写档案名称", trigger: ["input", "blur"] }],
};

const isEdit = computed(() => Boolean(props.profile?.id));
const roleLabel = computed(() => (props.role === "frps" ? "服务端 frps" : "客户端 frpc"));
/** EXTERNAL 以外都走「表单配置」通道（JSON 存库 → 后端原样写成 .json 文件） */
const isManaged = computed(() => model.configMode !== "EXTERNAL");

/** 配置库下拉选项 */
const libraryOptions = computed(() =>
  libraryItems.value.map((item) => ({
    label: `${item.name}（${item.updatedAt || "-"}）`,
    value: item.fileName,
  }))
);

/** 打开弹窗时把数据灌进表单（编辑）或清空（新增） */
watch(
  () => props.show,
  (visible) => {
    if (!visible) {
      return;
    }
    errorMessage.value = "";
    libraryFile.value = null;
    libraryItems.value = [];
    model.name = props.profile?.name || "";
    model.configPath = props.profile?.configPath || "";
    model.configMode = normalizeMode(props.profile?.configMode);
    model.writeBack = Boolean(props.profile?.writeBack);
    model.writeBackAvailable = Boolean(props.profile?.writeBack);
    model.autoStart = Boolean(props.profile?.autoStart);
    model.remark = props.profile?.remark || "";
    model.configText = props.profile?.config ? JSON.stringify(props.profile.config, null, 2) : "";
    if (isManaged.value) {
      loadLibrary();
    }
  },
  { immediate: true }
);

/** 关闭弹窗 */
function close() {
  emit("update:show", false);
}

/**
 * 归一化配置来源：库里历史档案可能存的是 MANAGED（原来「在网页中配置」那条路），
 * 现在网页入口只剩「表单生成」，所以非 EXTERNAL 一律当成 GENERATE 展示，避免来源按钮全不选中。
 */
function normalizeMode(mode) {
  return mode === "EXTERNAL" || !mode ? "EXTERNAL" : "GENERATE";
}

/**
 * 打开表单弹窗：把当前 JSON 解析成对象传进去，编辑已有配置时表单会自动预填。
 * 解析失败（内容不合法的历史数据）就当新增处理，至少能重新用表单生成一份。
 */
function openGenerator() {
  generatorVisible.value = true;
}

/** 当前编辑器内容 → 对象（空/非法为 null） */
const editorInitialConfig = computed(() => {
  const text = (model.configText || "").trim();
  if (!text) {
    return null;
  }
  try {
    const parsed = JSON.parse(text);
    return parsed && typeof parsed === "object" && !Array.isArray(parsed) ? parsed : null;
  } catch {
    return null;
  }
});

/** 已有配置时按钮叫「表单编辑」，空白时叫「表单生成」——同一个弹窗，两种语义 */
const generatorLabel = computed(() => (editorInitialConfig.value ? "表单编辑" : "表单生成"));

/** 生成器「应用到档案表单」：回填 JSON 编辑器 */
function applyGenerated(text) {
  model.configText = text || model.configText;
}

/** 加载配置库列表 */
async function loadLibrary() {
  loadingLibrary.value = true;
  try {
    libraryItems.value = await ConfigLibraryApi.list(props.role, { silent: true });
  } catch (error) {
    errorMessage.value = error?.message || "读取配置库失败";
  } finally {
    loadingLibrary.value = false;
  }
}

/** 从配置库读取一份配置，填入 JSON 编辑器 */
async function applyLibraryItem(fileName) {
  if (!fileName) {
    return;
  }
  try {
    const result = await ConfigLibraryApi.read(fileName, { silent: true });
    model.configText = result?.content || model.configText;
    notifySuccess("已从配置库载入配置");
  } catch (error) {
    errorMessage.value = error?.message || "读取配置库条目失败";
  }
}

/** 删除选中的配置库条目（二次确认） */
function deleteLibraryItem() {
  if (!libraryFile.value) {
    return;
  }
  const target = libraryFile.value;
  dialog.warning({
    title: "删除配置库条目",
    content: `确定删除配置库中的「${target}」？该操作会删除磁盘上的 JSON 文件。`,
    positiveText: "删除",
    negativeText: "取消",
    onPositiveClick: async () => {
      try {
        await ConfigLibraryApi.remove(target, { silent: true });
        notifySuccess("配置库条目已删除");
        libraryFile.value = null;
        await loadLibrary();
      } catch (error) {
        errorMessage.value = error?.message || "删除失败";
      }
    },
  });
}

/** 编辑器 / 外部面板报错时统一显示到弹窗 */
function handleEditorError(message) {
  errorMessage.value = message || "操作失败";
}

/**
 * 「用表单编辑」：把当前本地配置文件接管到表单。
 * 1) 后端把 toml/json 解析成 JSON（只读，不动原文件）；
 * 2) 弹窗告知：保存时会**写回这份文件**（覆盖前自动备份）；该格式不支持写回时则如实告知只存管理台；
 * 3) 确认后切来源 + 填内容 + 默认勾上写回 + 直接打开表单编辑，用户不用再点一次。
 */
async function handleUseForm() {
  const path = (model.configPath || "").trim();
  if (!path) {
    errorMessage.value = "请先填写配置文件路径，再用表单编辑";
    return;
  }
  usingForm.value = true;
  errorMessage.value = "";
  try {
    const result = await ProfileApi.parseExternalConfig(
      { role: props.role, configPath: path },
      { silent: true }
    );
    const config = result?.config;
    if (!config || typeof config !== "object" || Array.isArray(config)) {
      errorMessage.value = "这个配置文件里没有可以载入表单的内容";
      return;
    }
    const format = String(result?.format || "").toUpperCase();
    // 后端根据扩展名判定能否按原格式写回（yaml 等不支持）
    const canWriteBack = result?.writeBackSupported !== false;
    dialog.warning({
      title: "改用表单编辑这份配置",
      content: canWriteBack
        ? `将把${format ? " " + format + " " : ""}文件的内容载入表单。保存时会写回这份文件`
          + "（覆盖前自动备份到管理台的数据目录），这样用 docker 等方式启动的 frp 也能生效；"
          + "若只想在管理台里留一份，可在表单里关掉「保存时写回原文件」。"
        : `将把${format ? " " + format + " " : ""}文件的内容载入表单。该格式不支持写回，`
          + "保存后这套档案会改为「表单配置」（写到管理台自己的目录），原文件不会被修改或删除。",
      positiveText: "继续",
      negativeText: "取消",
      onPositiveClick: () => {
        model.configMode = "GENERATE";
        model.configText = JSON.stringify(config, null, 2);
        model.writeBack = canWriteBack;
        model.writeBackAvailable = canWriteBack;
        notifySuccess("已载入表单，可直接修改");
        generatorVisible.value = true;
      },
    });
  } catch (error) {
    errorMessage.value = error?.message || "读取配置文件失败";
  } finally {
    usingForm.value = false;
  }
}

/** 提交保存：表单生成的需先解析 JSON，本地文件必须有配置文件路径 */
async function handleSubmit() {
  errorMessage.value = "";
  try {
    await formRef.value?.validate();
  } catch {
    return;
  }

  let config = null;
  if (isManaged.value) {
    if (!model.configText.trim()) {
      errorMessage.value = "还没有配置内容：请点「表单生成」按提示填写后应用";
      return;
    }
    config = editorRef.value?.parseConfig();
    if (!config) {
      return;
    }
  } else if (!model.configPath.trim()) {
    errorMessage.value = "请填写配置文件路径，或改用「表单生成」";
    return;
  }

  saving.value = true;
  try {
    // 写回只在「表单配置 + 有目标文件 + 开关打开」时生效；其余情况仍写管理台托管目录
    const writeBack = isManaged.value && Boolean(model.writeBack) && Boolean(model.configPath.trim());
    const payload = {
      role: props.role,
      name: model.name.trim(),
      configMode: isManaged.value ? "MANAGED" : "EXTERNAL",
      configPath: isManaged.value
        ? (writeBack ? model.configPath.trim() : "")
        : model.configPath.trim(),
      config: isManaged.value ? config : null,
      writeBack,
      autoStart: model.autoStart,
      remark: model.remark.trim(),
    };
    const saved = isEdit.value
      ? await ProfileApi.update(props.profile.id, payload, { silent: true })
      : await ProfileApi.create(payload, { silent: true });
    notifySuccess(writeBack
      ? (isEdit.value ? "档案已更新，配置已写回原文件" : "档案已保存，配置已写回原文件")
      : (isEdit.value ? "档案已更新" : "档案已保存"));
    emit("saved", saved);
    close();
  } catch (error) {
    errorMessage.value = error?.message || "保存失败";
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <n-modal
    :show="show"
    preset="card"
    :style="{ width: '680px', maxWidth: '96vw' }"
    :title="isEdit ? '编辑配置档案' : '新增配置档案'"
    :bordered="false"
    @update:show="(value) => emit('update:show', value)"
  >
    <p class="modal-hint">
      为 {{ roleLabel }} 保存一套配置。同一角色可保存多套，每套都能单独运行。
    </p>

    <n-form ref="formRef" :model="model" :rules="rules" label-placement="top">
      <n-form-item label="档案名称" path="name">
        <n-input v-model:value="model.name" placeholder="如：生产服务端 / 测试客户端" maxlength="32" show-count />
      </n-form-item>

      <n-form-item label="配置来源">
        <n-radio-group v-model:value="model.configMode" size="small">
          <n-radio-button value="EXTERNAL">使用本地配置文件</n-radio-button>
          <n-radio-button value="GENERATE">表单配置</n-radio-button>
        </n-radio-group>
      </n-form-item>

      <!-- 外部配置文件 -->
      <external-config-panel
        v-if="!isManaged"
        v-model:config-path="model.configPath"
        :role="role"
        :profile-id="profile?.id || null"
        @error="handleEditorError"
        @use-form="handleUseForm"
        :converting="usingForm"
      />

      <!-- 表单生成：只读展示已添加的代理 / 配置摘要（不展示 JSON 原文） -->
      <template v-else>
        <!-- 写回开关：仅当这套档案来自某份本地文件时出现 -->
        <div v-if="model.writeBackAvailable" class="switch-row">
          <n-switch v-model:value="model.writeBack" size="small" />
          <div class="switch-row__text">
            <span class="switch-row__title">保存时写回原文件</span>
            <span class="switch-row__path">{{ model.configPath }}</span>
          </div>
        </div>
        <p v-if="model.writeBackAvailable && model.writeBack" class="writeback-hint">
          <app-icon name="info" :size="13" />
          保存会覆盖这份文件（覆盖前自动备份到数据目录的 configs/backup）；TOML 会按表单内容重新排版，手写注释不会保留。
        </p>

        <div class="gen-bar">
          <n-button size="small" type="primary" secondary @click="openGenerator">
            <template #icon><app-icon name="sparkle" :size="15" /></template>
            {{ generatorLabel }}
          </n-button>
          <n-select
            v-model:value="libraryFile"
            :options="libraryOptions"
            :loading="loadingLibrary"
            size="small"
            clearable
            placeholder="从配置库选择已保存的配置"
            class="gen-bar__select"
            @update:value="applyLibraryItem"
          />
          <n-button size="small" quaternary :disabled="!libraryFile" @click="deleteLibraryItem">
            删除
          </n-button>
        </div>

        <managed-config-editor
          ref="editorRef"
          :model-value="model.configText"
          :role="role"
          readonly
          @error="handleEditorError"
        />
      </template>

      <!-- 自启：管理台启动自动运行 + 后台心跳每 5 分钟检查一次 -->
      <div class="switch-row">
        <n-switch v-model:value="model.autoStart" size="small" />
        <div class="switch-row__text">
          <span class="switch-row__title">开启自启</span>
          <span class="switch-row__desc">
            管理台启动时自动运行这套配置；运行期间每 5 分钟检查一次，掉线会自动拉起。
            手动停止后本次不再自动拉起（重启管理台或手动运行后恢复）。
          </span>
        </div>
      </div>

      <n-form-item label="备注">
        <n-input
          v-model:value="model.remark"
          type="textarea"
          :autosize="{ minRows: 2, maxRows: 4 }"
          placeholder="这套配置用在哪台机器 / 什么场景（可空）"
          maxlength="200"
        />
      </n-form-item>

      <n-alert v-if="errorMessage" type="error" :bordered="false" class="modal-alert">
        {{ errorMessage }}
      </n-alert>
    </n-form>

    <template #footer>
      <div class="modal-footer">
        <span class="footer-tip">
          <app-icon name="info" :size="13" />
          「选择」会在部署本服务的这台电脑上弹出系统对话框
        </span>
        <div class="footer-buttons">
          <n-button quaternary @click="close">取消</n-button>
          <n-button type="primary" strong :loading="saving" @click="handleSubmit">
            {{ isEdit ? "保存修改" : "保存档案" }}
          </n-button>
        </div>
      </div>
    </template>

    <config-generator-modal
      v-model:show="generatorVisible"
      :role="role"
      :initial-config="editorInitialConfig"
      @apply="applyGenerated"
      @saved="loadLibrary"
    />
  </n-modal>
</template>

<style scoped>
.modal-hint {
  margin-bottom: var(--sp-4);
  font-size: var(--fs-sm);
  color: var(--c-text-secondary);
}

.mono-input :deep(input) {
  font-family: var(--font-mono);
  font-size: var(--fs-sm);
}

.path-row {
  display: flex;
  gap: var(--sp-2);
  width: 100%;
}

.path-row :deep(.n-input) {
  flex: 1 1 auto;
}

.gen-bar {
  display: flex;
  flex-wrap: wrap;
  gap: var(--sp-2);
  align-items: center;
  margin-bottom: var(--sp-3);
}

/* 写回原文件 / 自启开关：同样的整行开关样式 */
.switch-row {
  display: flex;
  gap: var(--sp-3);
  align-items: flex-start;
  padding: var(--sp-3);
  margin-bottom: var(--sp-2);
  border: 1px solid var(--c-border);
  border-radius: var(--r-md);
  background: var(--c-surface-soft);
}

.switch-row__text {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.switch-row__title {
  font-size: var(--fs-sm);
  font-weight: 600;
  color: var(--c-text-primary);
}

.switch-row__path {
  font-family: var(--font-mono);
  font-size: var(--fs-xs);
  color: var(--c-text-secondary);
  word-break: break-all;
}

.switch-row__desc {
  font-size: var(--fs-xs);
  line-height: 1.7;
  color: var(--c-text-secondary);
}

.writeback-hint {
  display: flex;
  gap: 6px;
  align-items: flex-start;
  margin-bottom: var(--sp-3);
  font-size: var(--fs-xs);
  color: var(--c-text-secondary);
}

.gen-bar__select {
  flex: 1 1 220px;
  min-width: 160px;
}

.modal-alert {
  margin: var(--sp-3) 0 var(--sp-4);
  border-radius: var(--r-md);
}

.modal-footer {
  display: flex;
  flex-wrap: wrap;
  gap: var(--sp-3);
  align-items: center;
  justify-content: space-between;
}

.footer-tip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

.footer-buttons {
  display: flex;
  gap: var(--sp-2);
  margin-left: auto;
}
</style>
