<script setup>
/**
 * 数据根目录选择弹窗（首次进入引导 + 系统设置里更换）。
 *
 * 为什么需要：数据库文件、上传的程序、上传/生成的配置文件都放在同一个根目录下，
 * 首次进入就让用户定好位置，比事后在设置里改（还要迁移数据）省事得多。
 *
 * 交互流程：
 * 1) 显示当前/默认位置与来源（默认位置 / 引导文件 / 启动参数）；
 * 2) 「选择目录」调后端弹系统目录对话框（浏览器拿不到本机绝对路径）；
 * 3) 选完先 preview：把「会搬哪些东西」摆出来，用户确认后才 apply；
 * 4) apply 成功后明确提示「重启服务后生效」——数据库路径在启动时已绑定，运行中换不了。
 *
 * 两种模式：
 * - welcome：首次进入，允许「就用默认位置」（只记一个开关，不重启）；
 * - settings：从设置页更换，不给「默认位置」按钮，避免误点。
 */
import { computed, ref, watch } from "vue";
import AppIcon from "@/components/common/AppIcon.vue";
import { FsApi, SettingsApi } from "@/util/ApiUtils";
import { ensureSettings, settingsState } from "@/util/settingsStore";

const props = defineProps({
  show: { type: Boolean, default: false },
  /** welcome（首次引导）/ settings（设置页更换） */
  mode: { type: String, default: "welcome" },
});

const emit = defineEmits(["update:show", "applied", "confirmed"]);

const target = ref("");
const preview = ref(null);
const result = ref(null);
const picking = ref(false);
const loading = ref(false);
const applying = ref(false);
const errorMessage = ref("");

const data = computed(() => settingsState.data || {});
const currentRoot = computed(() => data.value.rootDir || "");
const sourceLabel = computed(() => data.value.rootSourceLabel || "默认位置");
const switchable = computed(() => data.value.rootSwitchable !== false);
const isWelcome = computed(() => props.mode === "welcome");

/** 弹窗打开时重置为当前状态（每次重新进入都干净） */
watch(
  () => props.show,
  (visible) => {
    if (!visible) {
      return;
    }
    target.value = props.mode === "welcome" ? "" : currentRoot.value;
    preview.value = null;
    result.value = null;
    errorMessage.value = "";
  }
);

/** 调后端弹目录选择框 */
async function pickDirectory() {
  picking.value = true;
  errorMessage.value = "";
  try {
    const picked = await FsApi.pick(
      { kind: "dir", initialDir: target.value || currentRoot.value },
      { silent: true }
    );
    if (picked?.path) {
      target.value = picked.path;
      await loadPreview();
    }
  } catch (error) {
    errorMessage.value = error?.message || "调起目录选择框失败，请手动粘贴路径";
  } finally {
    picking.value = false;
  }
}

/** 预览：会搬哪些文件、目标是否可写 */
async function loadPreview() {
  const path = target.value.trim();
  if (!path) {
    preview.value = null;
    return;
  }
  loading.value = true;
  errorMessage.value = "";
  try {
    preview.value = await SettingsApi.previewRoot(path, { silent: true });
  } catch (error) {
    preview.value = null;
    errorMessage.value = error?.message || "检查目录失败";
  } finally {
    loading.value = false;
  }
}

/**
 * 执行切换：复制数据 + 写引导文件。
 * 若用户选的其实就是当前位置（applied=false），按「就用这里」处理：只记确认开关，不重启。
 */
async function apply() {
  const path = target.value.trim() || currentRoot.value;
  if (!path) {
    errorMessage.value = "请先选择目录";
    return;
  }
  applying.value = true;
  errorMessage.value = "";
  try {
    result.value = await SettingsApi.applyRoot(path, { silent: true });
    await ensureSettings({ force: true });
    if (result.value && result.value.applied === false) {
      // 目标与当前目录相同：不需要迁移，只需记录“已确认过根目录”
      await SettingsApi.confirmRoot({ silent: true });
      await ensureSettings({ force: true });
      emit("confirmed");
      emit("update:show", false);
      return;
    }
    emit("applied", result.value);
  } catch (error) {
    errorMessage.value = error?.message || "切换失败";
  } finally {
    applying.value = false;
  }
}

/** 就用默认位置：只记录「已引导」，不切目录也不重启 */
async function useDefault() {
  applying.value = true;
  errorMessage.value = "";
  try {
    await SettingsApi.confirmRoot({ silent: true });
    await ensureSettings({ force: true });
    emit("confirmed");
    emit("update:show", false);
  } catch (error) {
    errorMessage.value = error?.message || "保存失败";
  } finally {
    applying.value = false;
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
    :style="{ width: '560px', maxWidth: '94vw' }"
    :bordered="false"
    :mask-closable="false"
    @update:show="(value) => emit('update:show', value)"
  >
    <div class="root-setup">
      <span class="root-setup__icon"><app-icon name="folder" :size="22" /></span>
      <h2>{{ isWelcome ? "先选一个数据存放位置" : "更换数据存放位置" }}</h2>
      <p class="root-setup__desc">
        数据库文件、上传的 frps/frpc 程序、上传与生成的配置文件都会放在这个根目录下。
        以后备份或迁移，只需整个目录拷走。
      </p>

      <div class="root-setup__current">
        <span class="label">当前生效</span>
        <span class="path mono" :title="currentRoot">{{ currentRoot || "—" }}</span>
        <n-tag size="small" round :bordered="false">{{ sourceLabel }}</n-tag>
      </div>

      <n-alert
        v-if="data.pendingRootDir"
        type="warning"
        :bordered="false"
        class="root-setup__alert"
      >
        已切换到 {{ data.pendingRootDir }}，重启服务后生效；当前仍在读写旧位置。
      </n-alert>

      <n-alert v-if="!switchable" type="info" :bordered="false" class="root-setup__alert">
        根目录已通过启动参数 <code>app.root.dir</code> 固定，界面不能切换。
      </n-alert>

      <n-alert v-if="errorMessage" type="error" :bordered="false" class="root-setup__alert">
        {{ errorMessage }}
      </n-alert>

      <div class="root-setup__row">
        <n-input
          v-model:value="target"
          class="mono"
          :placeholder="isWelcome ? `留空则使用默认位置：${currentRoot}` : currentRoot"
          :disabled="!switchable"
          @blur="loadPreview"
        />
        <n-button secondary :loading="picking" :disabled="!switchable" @click="pickDirectory">
          <template #icon><app-icon name="folder" :size="15" /></template>
          选择目录
        </n-button>
      </div>

      <!-- 预览：会搬哪些东西 -->
      <div v-if="loading" class="root-setup__hint">正在检查目录…</div>
      <div v-else-if="preview" class="root-setup__preview">
        <div class="root-setup__preview-head">
          <span class="mono" :title="preview.rootDir">{{ preview.rootDir }}</span>
          <n-tag
            size="small"
            round
            :bordered="false"
            :type="preview.sameAsCurrent ? 'default' : preview.writable ? 'success' : 'error'"
          >
            {{ preview.sameAsCurrent ? "就是当前位置" : preview.writable ? "可写入" : "不可写入" }}
          </n-tag>
        </div>
        <ul class="root-setup__items">
          <li v-for="item in preview.items" :key="item">
            <app-icon name="check" :size="13" />{{ item }}
          </li>
        </ul>
        <p v-for="warning in preview.warnings" :key="warning" class="root-setup__warning">
          <app-icon name="warning" :size="13" />{{ warning }}
        </p>
        <p class="root-setup__note">
          <app-icon name="info" :size="13" />
          迁移是「复制」：旧目录会原样保留，确认新位置好用后可自行删除。
        </p>
      </div>

      <!-- 执行结果 -->
      <n-alert v-if="result" type="success" :bordered="false" class="root-setup__alert">
        {{ result.message }}（新位置：{{ result.rootDir }}）
        <template v-if="result.restartRequired">请重启管理台服务后再使用。</template>
      </n-alert>
      <ul v-if="result && result.warnings?.length" class="root-setup__items">
        <li v-for="warning in result.warnings" :key="warning">
          <app-icon name="warning" :size="13" />{{ warning }}
        </li>
      </ul>
    </div>

    <template #footer>
      <div class="root-setup__footer">
        <n-button quaternary @click="close()">
          {{ isWelcome ? "稍后再说" : "取消" }}
        </n-button>
        <n-button v-if="isWelcome" secondary :loading="applying" @click="useDefault">
          就用默认位置
        </n-button>
        <n-button
          type="primary"
          strong
          :loading="applying"
          :disabled="!switchable || Boolean(result)"
          @click="apply"
        >
          <template #icon><app-icon name="check" :size="15" /></template>
          使用这个目录
        </n-button>
      </div>
    </template>
  </n-modal>
</template>

<style scoped>
.root-setup {
  display: flex;
  flex-direction: column;
  gap: var(--sp-3);
}

.root-setup__icon {
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  border-radius: var(--r-sm);
  background: var(--c-brand-050);
  color: var(--c-brand-600);
}

.root-setup h2 {
  font-size: var(--fs-lg);
  font-weight: 650;
  color: var(--c-ink-900);
}

.root-setup__desc {
  font-size: var(--fs-sm);
  color: var(--c-text-muted);
  line-height: 1.7;
}

.root-setup__current {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
  padding: var(--sp-2) var(--sp-3);
  border-radius: var(--r-sm);
  background: var(--c-surface-soft);
  border: 1px solid var(--c-border);
  font-size: var(--fs-xs);
}

.root-setup__current .label {
  color: var(--c-text-muted);
  flex: 0 0 auto;
}

.root-setup__current .path {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.root-setup__row {
  display: flex;
  gap: var(--sp-2);
}

.root-setup__row :deep(.n-input) {
  flex: 1 1 auto;
}

.root-setup__alert {
  border-radius: var(--r-sm);
  font-size: var(--fs-xs);
}

.root-setup__hint {
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

.root-setup__preview {
  padding: var(--sp-3);
  border-radius: var(--r-sm);
  border: 1px dashed var(--c-border);
}

.root-setup__preview-head {
  display: flex;
  align-items: center;
  gap: var(--sp-2);
  margin-bottom: var(--sp-2);
  font-size: var(--fs-xs);
}

.root-setup__preview-head .mono {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--c-text);
}

.root-setup__items {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

.root-setup__items li {
  display: flex;
  align-items: center;
  gap: 6px;
}

.root-setup__warning {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 6px;
  font-size: var(--fs-xs);
  color: var(--c-warning-ink, #b4690e);
}

.root-setup__note {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: var(--sp-2);
  padding-top: var(--sp-2);
  border-top: 1px dashed var(--c-border);
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

.root-setup__footer {
  display: flex;
  justify-content: flex-end;
  gap: var(--sp-2);
}

.mono {
  font-family: var(--font-mono);
  font-size: var(--fs-sm);
}
</style>
