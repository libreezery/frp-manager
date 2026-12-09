<script setup>
/**
 * 配置档案管理页（服务端 / 客户端共用，角色由路由 meta.role 决定）。
 * 1) 列表展示该角色保存的**所有**配置档案（卡片由 ProfileCard 渲染）；
 * 2) 每张卡片可直接 运行/停止、看配置内容、看日志、编辑、删除；
 * 3) 没有「当前启用」概念——多套配置可以同时运行，不存在"当前那一套"；
 * 4) 列表为空时引导新增档案（程序路径在「系统设置」里配置）。
 */
import { computed, ref, watch } from "vue";
import { useDialog } from "naive-ui";
import { useRoute, useRouter } from "vue-router";
import AppIcon from "@/components/common/AppIcon.vue";
import { ProfileApi, RuntimeApi } from "@/util/ApiUtils";
import { notifyError, notifySuccess, notifyWarning } from "@/util/notify";
import ProfileCard from "./components/ProfileCard.vue";
import ProfileFormModal from "./components/ProfileFormModal.vue";
import ProfilePreviewModal from "@/components/common/ProfilePreviewModal.vue";
import RuntimeLogModal from "@/components/common/RuntimeLogModal.vue";

const route = useRoute();
const router = useRouter();
const dialog = useDialog();

const role = computed(() => route.meta?.role || "frps");
const roleLabel = computed(() => (role.value === "frps" ? "服务端 frps" : "客户端 frpc"));

const profiles = ref([]);
const loading = ref(true);
const errorMessage = ref("");
const startingId = ref(0);
const stoppingId = ref(0);
/** 正在切换自启的档案 id（开关 loading） */
const togglingAutoId = ref(0);

// 运行日志弹窗
const logVisible = ref(false);
const logLoading = ref(false);
const logError = ref("");
const logContent = ref("");
const logTarget = ref(null);

const modalVisible = ref(false);
const editingProfile = ref(null);

const previewVisible = ref(false);
const previewLoading = ref(false);
const previewText = ref("");
const previewPath = ref("");

/** 加载当前角色的档案列表 */
async function loadProfiles() {
  loading.value = true;
  errorMessage.value = "";
  try {
    profiles.value = await ProfileApi.list({ role: role.value }, { silent: true });
  } catch (error) {
    errorMessage.value = error?.message || "加载档案失败";
  } finally {
    loading.value = false;
  }
}

/** 打开新增弹窗 */
function openCreate() {
  editingProfile.value = null;
  modalVisible.value = true;
}

/** 打开编辑弹窗 */
function openEdit(profile) {
  editingProfile.value = profile;
  modalVisible.value = true;
}

/** 保存成功后刷新列表 */
function handleSaved() {
  loadProfiles();
}

/**
 * 支持从「代理总览」等页面直接落在某套配置的编辑弹窗：`/clients?edit=<profileId>`。
 * 列表加载完成或查询参数变化时都尝试打开一次，打开后把 query 清掉，避免反复弹窗。
 */
function openFromQuery() {
  const editId = route.query.edit;
  if (!editId) {
    return;
  }
  const target = profiles.value.find((item) => String(item.id) === String(editId));
  if (target) {
    openEdit(target);
    router.replace({ name: route.name, query: {} });
  }
}

watch(() => [route.query.edit, profiles.value.length], openFromQuery, { immediate: true });

/** 直接运行这套配置（不用回概览） */
async function handleRun(profile) {
  startingId.value = profile.id;
  try {
    const result = await RuntimeApi.start({ profileId: profile.id }, { silent: true });
    if (result?.started) {
      notifySuccess(`已启动：${result.profileName}（PID ${result.pid}）`);
    } else {
      notifyWarning(result?.message || "启动失败");
      openLog({ id: result?.instanceId, profileName: result?.profileName || profile.name, logFile: result?.logFile || "" });
    }
    await loadProfiles();
  } catch (error) {
    notifyError(error?.message || "启动失败");
  } finally {
    startingId.value = 0;
  }
}

/** 停止这套配置（二次确认：可能影响正在穿透的连接） */
function handleStop(profile) {
  if (!profile.instanceId) {
    notifyWarning("这套配置没有正在运行的实例，请刷新后再试");
    loadProfiles();
    return;
  }
  dialog.warning({
    title: "停止运行",
    content: `确定停止「${profile.name}」（PID ${profile.pid}）？`,
    positiveText: "停止",
    negativeText: "取消",
    onPositiveClick: () => stopProfile(profile),
  });
}

async function stopProfile(profile) {
  stoppingId.value = profile.instanceId;
  try {
    await RuntimeApi.stop({ instanceId: profile.instanceId }, { silent: true });
    notifySuccess(`已停止：${profile.name}`);
    await loadProfiles();
  } catch (error) {
    notifyError(error?.message || "停止失败");
  } finally {
    stoppingId.value = 0;
  }
}

/**
 * 切换「自启」：开启后管理台启动自动运行 + 后台心跳每 5 分钟守护。
 * 成功后只就地更新卡片上的标记，不整页刷新（避免列表闪动）。
 */
async function handleAutoStart({ profile, enabled }) {
  togglingAutoId.value = profile.id;
  try {
    await ProfileApi.setAutoStart(profile.id, enabled, { silent: true });
    profile.autoStart = enabled;
    notifySuccess(enabled
      ? `已开启自启：${profile.name}（管理台启动时自动运行，掉线会自动拉起）`
      : `已关闭自启：${profile.name}`);
  } catch (error) {
    notifyError(error?.message || "设置自启失败");
    await loadProfiles();
  } finally {
    togglingAutoId.value = 0;
  }
}

/** 看这套配置的运行日志（取最近一次实例） */
async function openLog(item) {
  logTarget.value = item;
  logContent.value = "";
  logError.value = "";
  logVisible.value = true;
  if (!item?.id) {
    logLoading.value = false;
    logError.value = "这套配置还没有运行记录";
    return;
  }
  logLoading.value = true;
  try {
    const data = await RuntimeApi.log({ instanceId: item.id, lines: 300 }, { silent: true });
    logContent.value = data?.tail || "";
  } catch (error) {
    logError.value = error?.message || "读取日志失败";
  } finally {
    logLoading.value = false;
  }
}

/** 卡片上的「日志」：运行中优先用当前实例，否则用最近一次实例 */
async function handleLog(profile) {
  if (profile.instanceId) {
    openLog({ id: profile.instanceId, profileName: profile.name, logFile: "" });
    return;
  }
  // 没有运行实例时，用最近一次运行记录里的日志
  try {
    const runtime = await RuntimeApi.list({ silent: true });
    const last = (runtime?.recent || []).find((item) => item.profileId === profile.id);
    openLog({ id: last?.id, profileName: profile.name, logFile: last?.logFile || "" });
  } catch (error) {
    notifyError(error?.message || "读取日志失败");
  }
}

/** 删除档案（二次确认；运行中的档案后端会拒绝，提示先停止） */
function handleDelete(profile) {
  dialog.warning({
    title: "删除配置档案",
    content: profile.running
      ? `「${profile.name}」正在运行，请先停止再删除。`
      : `确定删除档案「${profile.name}」？该操作只删除记录，不会删除磁盘上的文件。`,
    positiveText: "删除",
    negativeText: "取消",
    onPositiveClick: async () => {
      try {
        await ProfileApi.remove(profile.id, { silent: true });
        notifySuccess("档案已删除");
        await loadProfiles();
      } catch (error) {
        errorMessage.value = error?.message || "删除失败";
      }
    },
  });
}

/** 预览当前生效的配置内容（本地文件读盘 / 表单配置读库里的 JSON） */
async function handlePreview(profile) {
  previewVisible.value = true;
  previewLoading.value = true;
  previewText.value = "";
  previewPath.value = profile.configPath || "";
  try {
    const result = await ProfileApi.preview(profile.id, { silent: true });
    previewText.value = result?.content || "（空）";
    previewPath.value = result?.configPath || previewPath.value;
  } catch (error) {
    previewText.value = `读取失败：${error?.message || "未知错误"}`;
  } finally {
    previewLoading.value = false;
  }
}

watch(
  () => role.value,
  () => {
    modalVisible.value = false;
    previewVisible.value = false;
    logVisible.value = false;
    loadProfiles();
  },
  { immediate: true }
);
</script>

<template>
  <div class="profiles">
    <!-- ==================== 顶部操作条 ==================== -->
    <header class="profiles__head">
      <div>
        <h1 class="page-title">{{ roleLabel }}配置</h1>
        <p class="page-subtitle">
          这里只列你保存的所有配置档案；每套都可以单独运行，多套可以同时跑。
        </p>
      </div>
      <div class="profiles__head-actions">
        <n-button type="primary" strong @click="openCreate">
          <template #icon><app-icon name="check" :size="16" /></template>
          新增配置
        </n-button>
      </div>
    </header>

    <n-alert v-if="errorMessage" type="error" :bordered="false" class="profiles__alert">
      {{ errorMessage }}
      <template #action>
        <n-button size="small" secondary @click="loadProfiles">重试</n-button>
      </template>
    </n-alert>

    <!-- ==================== 骨架 / 空态 / 列表 ==================== -->
    <div v-if="loading" class="profile-grid">
      <div v-for="i in 2" :key="i" class="profile-card-skeleton">
        <n-skeleton text :repeat="4" />
      </div>
    </div>

    <n-empty v-else-if="!profiles.length" description="还没有保存任何配置档案（先去系统设置确认程序路径）" class="profiles__empty">
      <template #extra>
        <n-button type="primary" secondary @click="openCreate">新增配置档案</n-button>
      </template>
    </n-empty>

    <div v-else class="profile-grid">
      <profile-card
        v-for="profile in profiles"
        :key="profile.id"
        :profile="profile"
        :starting="startingId === profile.id"
        :stopping="Boolean(profile.instanceId) && stoppingId === profile.instanceId"
        :toggling-auto="togglingAutoId === profile.id"
        @preview="handlePreview"
        @run="handleRun"
        @stop="handleStop"
        @log="handleLog"
        @edit="openEdit"
        @remove="handleDelete"
        @auto-start="handleAutoStart"
      />
    </div>

    <profile-form-modal
      v-model:show="modalVisible"
      :role="role"
      :profile="editingProfile"
      @saved="handleSaved"
    />

    <runtime-log-modal
      v-model:show="logVisible"
      :title="logTarget ? `${logTarget.profileName} 运行日志` : '运行日志'"
      :log-file="logTarget?.logFile || ''"
      :content="logContent"
      :loading="logLoading"
      :error-message="logError"
    />

    <profile-preview-modal
      v-model:show="previewVisible"
      :path="previewPath"
      :text="previewText"
      :loading="previewLoading"
    />
  </div>
</template>

<style scoped>
.profiles {
  display: flex;
  flex-direction: column;
  gap: var(--sp-5);
}

.profiles__head {
  display: flex;
  flex-wrap: wrap;
  gap: var(--sp-3);
  align-items: flex-end;
  justify-content: space-between;
}

.profiles__head-actions {
  display: flex;
  gap: var(--sp-2);
}

.profiles__alert {
  border-radius: var(--r-md);
}

.profiles__empty {
  padding: var(--sp-10) 0;
  background: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--r-lg);
}

.profile-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--sp-4);
}

.profile-card-skeleton {
  padding: var(--sp-4) var(--sp-5);
  border-radius: var(--r-lg);
  background: var(--c-surface);
  border: 1px solid var(--c-border);
}

/* ==================== 响应式 ==================== */
@media (max-width: 960px) {
  .profile-grid {
    grid-template-columns: minmax(0, 1fr);
  }

}

@media (max-width: 560px) {
  .profiles__head-actions {
    width: 100%;
  }

  .profiles__head-actions :deep(.n-button) {
    flex: 1 1 auto;
  }
}
</style>
