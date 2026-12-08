<script setup>
/**
 * 远程端管理弹窗（frps 跑在别处时用）。
 *
 * 为什么需要：frps 常常不在管理台这台机器上——服务器上 docker 起一份就够了。
 * 那种场景下没有本地运行实例、也没有本地配置可读，只能让用户告诉管理台「面板在哪、账号是什么」，
 * 监控页再拿这份配置去读面板。
 *
 * 两种视图（mode）：
 * - list：远程端列表（名称 + 面板地址 + 编辑/删除），底部「新增远程端」；
 * - form：名称/地址/端口/TLS/账号/密码/备注 + 「测试连接」（拿当前填的值直接打面板，存前先验证）。
 *
 * 凭据约定：后端不回传密码明文，编辑时密码留空表示沿用原密码。
 *
 * —— 分区索引 ——
 * 状态与派生 —— 约 30-75
 * 列表操作   —— 约 76-120 —— loadPanels / openCreate / openEdit / backToList / deletePanel
 * 表单操作   —— 约 121-175 —— buildPayload / savePanel / testConnection
 * 模板       —— 约 180-330
 * 样式       —— 约 331-420
 */
import { computed, reactive, ref, watch } from "vue";
import { useDialog } from "naive-ui";
import AppIcon from "@/components/common/AppIcon.vue";
import { MonitorRemoteApi } from "@/util/ApiUtils";
import { notifySuccess } from "@/util/notify";

const props = defineProps({
  show: { type: Boolean, default: false },
  /** 打开时直接编辑这条远程端（从监控页「检查远程端」进来） */
  editId: { type: Number, default: null },
});

const emit = defineEmits(["update:show", "changed"]);

const dialog = useDialog();

const panels = ref([]);
const loading = ref(false);
const saving = ref(false);
const testing = ref(false);
const errorMessage = ref("");
const probeResult = ref(null);
/** list（列表） / form（新增或编辑） */
const mode = ref("list");

const form = reactive({
  id: null,
  name: "",
  host: "",
  port: 7500,
  tls: false,
  username: "",
  password: "",
  remark: "",
});

const isEdit = computed(() => Boolean(form.id));
const title = computed(() => (mode.value === "form" ? (isEdit.value ? "编辑远程端" : "新增远程端") : "远程端配置"));
/** 编辑已有远程端且库里存过密码 → 密码留空表示不改 */
const passwordPlaceholder = computed(() =>
  isEdit.value && panels.value.find((item) => item.id === form.id)?.hasPassword
    ? "留空表示不修改原密码"
    : "面板没设密码可留空"
);

/* ==================== 状态与派生 ==================== */

/** 打开弹窗：加载列表；带 editId 就直接进表单 */
watch(
  () => props.show,
  (visible) => {
    if (!visible) {
      return;
    }
    errorMessage.value = "";
    probeResult.value = null;
    mode.value = "list";
    loadPanels(props.editId);
  }
);

/** 拉远程端列表；带 focusId 时进入该条的编辑表单 */
async function loadPanels(focusId = null) {
  loading.value = true;
  try {
    panels.value = await MonitorRemoteApi.list({ silent: true });
    if (focusId) {
      const target = panels.value.find((item) => item.id === focusId);
      if (target) {
        openEdit(target);
      }
    }
  } catch (error) {
    errorMessage.value = error?.message || "读取远程端失败";
  } finally {
    loading.value = false;
  }
}

/* ==================== 列表操作 ==================== */

/** 新增：清空表单 */
function openCreate() {
  Object.assign(form, {
    id: null,
    name: "",
    host: "",
    port: 7500,
    tls: false,
    username: "",
    password: "",
    remark: "",
  });
  probeResult.value = null;
  errorMessage.value = "";
  mode.value = "form";
}

/** 编辑：回填表单（密码不回显） */
function openEdit(panel) {
  Object.assign(form, {
    id: panel.id,
    name: panel.name || "",
    host: panel.host || "",
    port: panel.port || 7500,
    tls: Boolean(panel.tls),
    username: panel.username || "",
    password: "",
    remark: panel.remark || "",
  });
  probeResult.value = null;
  errorMessage.value = "";
  mode.value = "form";
}

/** 返回列表 */
function backToList() {
  mode.value = "list";
  probeResult.value = null;
  errorMessage.value = "";
}

/** 删除（二次确认） */
function deletePanel(panel) {
  dialog.warning({
    title: "删除远程端",
    content: `确定删除「${panel.name}」？只删配置，不影响服务器上的 frps。`,
    positiveText: "删除",
    negativeText: "取消",
    onPositiveClick: async () => {
      try {
        await MonitorRemoteApi.remove(panel.id, { silent: true });
        notifySuccess("远程端已删除");
        await loadPanels();
        emit("changed");
      } catch (error) {
        errorMessage.value = error?.message || "删除失败";
      }
    },
  });
}

/* ==================== 表单操作 ==================== */

/** 表单 → 请求体（端口转数字，空值交给后端校验报错） */
function buildPayload() {
  return {
    id: form.id || null,
    name: form.name.trim(),
    host: form.host.trim(),
    port: Number(form.port) || 0,
    tls: Boolean(form.tls),
    username: form.username.trim(),
    password: form.password,
    remark: form.remark.trim(),
  };
}

/** 保存：新增或更新，成功后回列表并通知监控页刷新 */
async function savePanel() {
  saving.value = true;
  errorMessage.value = "";
  try {
    const payload = buildPayload();
    if (isEdit.value) {
      await MonitorRemoteApi.update(form.id, payload, { silent: true });
      notifySuccess("远程端已更新");
    } else {
      await MonitorRemoteApi.create(payload, { silent: true });
      notifySuccess("远程端已保存");
    }
    emit("changed");
    await loadPanels();
    mode.value = "list";
  } catch (error) {
    errorMessage.value = error?.message || "保存失败";
  } finally {
    saving.value = false;
  }
}

/** 测试连接：用当前填的值打一次面板，把版本号/失败原因摊开 */
async function testConnection() {
  testing.value = true;
  errorMessage.value = "";
  probeResult.value = null;
  try {
    probeResult.value = await MonitorRemoteApi.test(buildPayload(), { silent: true });
  } catch (error) {
    errorMessage.value = error?.message || "测试连接失败";
  } finally {
    testing.value = false;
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
    :title="title"
    :style="{ width: '640px', maxWidth: '96vw' }"
    :bordered="false"
    @update:show="(value) => emit('update:show', value)"
  >
    <p class="remote-hint">
      服务器上的 frps 不在这台机器上跑时，填它的面板地址即可在「运行监控」里看数据。
      面板需在 frps 配置里开启 <code>webServer</code>。
    </p>

    <n-alert v-if="errorMessage" type="error" :bordered="false" class="remote-alert">
      {{ errorMessage }}
    </n-alert>

    <!-- 列表 -->
    <template v-if="mode === 'list'">
      <n-spin :show="loading">
        <div v-if="!panels.length" class="remote-empty">
          <app-icon name="server" :size="26" />
          <p>还没有配置远程端</p>
          <span>frps 跑在本机的话不用配，直接看运行中的实例即可。</span>
        </div>

        <ul v-else class="remote-list">
          <li v-for="panel in panels" :key="panel.id" class="remote-item">
            <div class="remote-item__main">
              <div class="remote-item__head">
                <strong>{{ panel.name }}</strong>
                <span class="remote-item__url mono">{{ panel.panelUrl }}</span>
                <n-tag v-if="panel.tls" size="tiny" :bordered="false" type="success">TLS</n-tag>
                <n-tag v-if="panel.username" size="tiny" :bordered="false" type="info">
                  {{ panel.username }}
                </n-tag>
              </div>
              <span v-if="panel.remark" class="remote-item__remark">{{ panel.remark }}</span>
            </div>
            <div class="remote-item__ops">
              <n-button size="tiny" quaternary @click="openEdit(panel)">编辑</n-button>
              <n-button size="tiny" quaternary type="error" @click="deletePanel(panel)">删除</n-button>
            </div>
          </li>
        </ul>
      </n-spin>
    </template>

    <!-- 表单 -->
    <template v-else>
      <n-form label-placement="top">
        <div class="remote-form__row">
          <n-form-item label="名称" class="remote-form__name">
            <n-input v-model:value="form.name" placeholder="如：阿里云 HK / 公司内网 frps" maxlength="32" />
          </n-form-item>
          <n-form-item label="面板端口">
            <n-input-number v-model:value="form.port" :min="1" :max="65535" class="remote-form__port" />
          </n-form-item>
        </div>

        <n-form-item label="面板地址">
          <n-input v-model:value="form.host" placeholder="服务器 IP 或域名，如 1.2.3.4（不要带 http://）" />
        </n-form-item>

        <n-form-item label="面板 TLS">
          <n-switch v-model:value="form.tls" size="small" />
          <span class="remote-form__tip">frps 配了 [webServer.tls] 就打开（用 https 访问面板）</span>
        </n-form-item>

        <div class="remote-form__row">
          <n-form-item label="面板用户名（可空）" class="remote-form__name">
            <n-input v-model:value="form.username" placeholder="匿名面板留空" />
          </n-form-item>
          <n-form-item label="面板密码" class="remote-form__name">
            <n-input
              v-model:value="form.password"
              type="password"
              show-password-on="click"
              :placeholder="passwordPlaceholder"
            />
          </n-form-item>
        </div>

        <n-form-item label="备注（可空）">
          <n-input v-model:value="form.remark" placeholder="用途 / 机器位置" maxlength="200" />
        </n-form-item>
      </n-form>

      <n-alert
        v-if="probeResult"
        :type="probeResult.ok ? 'success' : 'warning'"
        :bordered="false"
        class="remote-alert"
      >
        {{ probeResult.message }}
        <template v-if="probeResult.ok && probeResult.server">
          <span v-if="probeResult.server.bindPort" class="remote-probe">
            · bindPort {{ probeResult.server.bindPort }}
          </span>
          <span v-if="probeResult.server.vhostHTTPPort" class="remote-probe">
            · HTTP {{ probeResult.server.vhostHTTPPort }}
          </span>
        </template>
      </n-alert>
    </template>

    <template #footer>
      <div class="remote-footer">
        <n-button quaternary @click="mode === 'list' ? close() : backToList()">
          {{ mode === "list" ? "关闭" : "返回列表" }}
        </n-button>
        <div class="remote-footer__right">
          <template v-if="mode === 'form'">
            <n-button size="small" secondary :loading="testing" @click="testConnection">
              测试连接
            </n-button>
            <n-button size="small" type="primary" strong :loading="saving" @click="savePanel">
              {{ isEdit ? "保存修改" : "保存" }}
            </n-button>
          </template>
          <n-button v-else size="small" type="primary" strong @click="openCreate">
            <template #icon><app-icon name="server" :size="15" /></template>
            新增远程端
          </n-button>
        </div>
      </div>
    </template>
  </n-modal>
</template>

<style scoped>
.remote-hint {
  margin-bottom: var(--sp-3);
  font-size: var(--fs-sm);
  color: var(--c-text-secondary);
}

.remote-hint code {
  padding: 0 4px;
  border-radius: var(--r-xs);
  background: var(--c-bg-sunken);
  font-family: var(--font-mono);
}

.remote-alert {
  margin-bottom: var(--sp-3);
}

.remote-empty {
  display: flex;
  flex-direction: column;
  gap: 4px;
  align-items: center;
  padding: var(--sp-6) 0;
  color: var(--c-text-secondary);
  text-align: center;
}

.remote-empty p {
  margin: 0;
  font-weight: 600;
  color: var(--c-text-primary);
}

.remote-empty span {
  font-size: var(--fs-xs);
}

.remote-list {
  display: flex;
  flex-direction: column;
  gap: var(--sp-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.remote-item {
  display: flex;
  gap: var(--sp-3);
  align-items: center;
  justify-content: space-between;
  padding: var(--sp-3);
  border: 1px solid var(--c-border);
  border-radius: var(--r-md);
}

.remote-item__main {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.remote-item__head {
  display: flex;
  flex-wrap: wrap;
  gap: var(--sp-2);
  align-items: center;
}

.remote-item__url {
  font-size: var(--fs-xs);
  color: var(--c-text-secondary);
}

.remote-item__remark {
  font-size: var(--fs-xs);
  color: var(--c-text-secondary);
}

.remote-item__ops {
  display: flex;
  flex: 0 0 auto;
  gap: 2px;
}

.remote-form__row {
  display: flex;
  gap: var(--sp-3);
}

.remote-form__name {
  flex: 1 1 auto;
}

.remote-form__port {
  width: 140px;
}

.remote-form__tip {
  margin-left: var(--sp-2);
  font-size: var(--fs-xs);
  color: var(--c-text-secondary);
}

.remote-probe {
  font-size: var(--fs-xs);
  color: var(--c-text-secondary);
}

.mono {
  font-family: var(--font-mono);
}

.remote-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.remote-footer__right {
  display: flex;
  gap: var(--sp-2);
  align-items: center;
}
</style>
