<script setup>
/**
 * 运行弹窗：选角色（服务端 frps / 客户端 frpc）→ 勾选一套或多套配置 → 启动。
 *
 * 为什么按「档案」勾选而不是全局一个开关：
 * 一个档案 = 一份配置，多勾几份就是多进程并行（比如本机同时跑多个 frpc 各带不同 [[proxies]]）。
 * 后端一个档案同时只允许一个进程，所以已在运行的档案在前端就置灰，避免点了才报错。
 *
 * 启动是逐个进行的：某个档案失败不影响其它档案。
 * 失败信息分两段展示——上面一句「结论」（后端把常见错误翻成人话），
 * 下面用 LogConsole 日志框显示 frp 原始输出，还能一键打开完整日志。
 */
import { computed, ref, watch } from "vue";
import AppIcon from "@/components/common/AppIcon.vue";
import LogConsole from "@/components/common/LogConsole.vue";
import { RuntimeApi } from "@/util/ApiUtils";
import { notifySuccess, notifyWarning } from "@/util/notify";

const props = defineProps({
  show: { type: Boolean, default: false },
});

const emit = defineEmits(["update:show", "started", "view-log"]);

const role = ref("frps");
const candidates = ref([]);
const selected = ref([]);
const loading = ref(false);
const starting = ref(false);
/** 读取候选失败 */
const errors = ref([]);
/** 启动失败详情（结构见后端 StartResultDTO；已产生的失败带 instanceId 可看完整日志） */
const failures = ref([]);

/** 当前角色可选档案 */
const roleCandidates = computed(() => candidates.value.filter((item) => item.role === role.value));
/** 可启动的档案 id */
const runnableIds = computed(() => roleCandidates.value.filter((item) => item.runnable).map((item) => item.profileId));
/** 当前角色下运行中的数量 */
const runningCount = computed(() => roleCandidates.value.filter((item) => item.running).length);
/** 全选状态：可运行的都被选中 */
const allSelected = computed(
  () => runnableIds.value.length > 0 && runnableIds.value.every((id) => selected.value.includes(id))
);

/** 打开时加载候选并清空选择 */
watch(
  () => props.show,
  (visible) => {
    if (!visible) {
      return;
    }
    selected.value = [];
    errors.value = [];
    failures.value = [];
    loadCandidates();
  }
);

/** 拉取两个角色的候选档案（一次取全，切 tab 不用再请求） */
async function loadCandidates() {
  loading.value = true;
  try {
    candidates.value = (await RuntimeApi.candidates({}, { silent: true })) || [];
  } catch (error) {
    errors.value = [error?.message || "读取可运行档案失败"];
  } finally {
    loading.value = false;
  }
}

/** 勾选/取消单个档案 */
function toggle(item) {
  if (!item.runnable) {
    return;
  }
  const index = selected.value.indexOf(item.profileId);
  if (index >= 0) {
    selected.value.splice(index, 1);
  } else {
    selected.value.push(item.profileId);
  }
}

/** 全选 / 取消全选（只作用于可运行项） */
function toggleAll() {
  if (allSelected.value) {
    selected.value = selected.value.filter((id) => !runnableIds.value.includes(id));
  } else {
    selected.value = Array.from(new Set([...selected.value, ...runnableIds.value]));
  }
}

/** 逐个启动选中的档案，失败信息按「结论 + 日志」收集 */
async function handleStart() {
  const items = roleCandidates.value.filter(
    (item) => item.runnable && selected.value.includes(item.profileId)
  );
  if (!items.length) {
    return;
  }
  starting.value = true;
  errors.value = [];
  failures.value = [];
  const started = [];
  for (const item of items) {
    try {
      const result = await RuntimeApi.start({ profileId: item.profileId }, { silent: true });
      if (result?.started) {
        started.push(result);
      } else {
        // 启动后立即退出：后端带回了实例 id 与日志尾巴
        failures.value.push(result);
      }
    } catch (error) {
      // 参数类错误（未配程序 / 配置缺失 / 已在运行 / 端口冲突）
      failures.value.push({
        instanceId: 0,
        profileName: item.name,
        role: item.role,
        message: error?.message || "启动失败",
        logTail: "",
        logFile: "",
      });
    }
  }
  starting.value = false;
  if (started.length) {
    emit("started", started);
    if (!failures.value.length) {
      notifySuccess(`已启动 ${started.length} 个进程`);
    } else {
      notifyWarning(`已启动 ${started.length} 个，${failures.value.length} 个失败`);
    }
  }
  if (!failures.value.length) {
    emit("update:show", false);
  } else {
    // 失败时保持弹窗：结论与日志都摆出来，改完可直接重试
    selected.value = [];
    await loadCandidates();
  }
}
</script>

<template>
  <n-modal
    :show="show"
    preset="card"
    :style="{ width: '600px', maxWidth: '94vw' }"
    :bordered="false"
    :mask-closable="!starting"
    @update:show="(value) => emit('update:show', value)"
  >
    <div class="run-modal">
      <header class="run-modal__head">
        <span class="run-modal__icon"><app-icon name="power" :size="20" /></span>
        <div>
          <h2>运行 frp 进程</h2>
          <p>勾选一套或多套配置即可并行启动多个进程；同一套配置同时只会有一个进程。</p>
        </div>
      </header>

      <n-radio-group v-model:value="role" size="small" class="run-modal__roles">
        <n-radio-button value="frps">服务端 frps</n-radio-button>
        <n-radio-button value="frpc">客户端 frpc</n-radio-button>
      </n-radio-group>

      <div class="run-modal__bar">
        <n-button size="tiny" quaternary :disabled="!runnableIds.length" @click="toggleAll">
          {{ allSelected ? "取消全选" : "全选可运行" }}
        </n-button>
        <span class="run-modal__count">
          可运行 {{ runnableIds.length }} 套
          <template v-if="runningCount"> · 运行中 {{ runningCount }} 个</template>
        </span>
      </div>

      <div v-if="loading" class="run-modal__hint">正在读取配置档案…</div>
      <div v-else-if="!roleCandidates.length" class="run-modal__empty">
        <app-icon name="info" :size="15" />
        这个角色还没有配置档案，先到
        <button class="link" @click="emit('update:show', false)">服务端 / 客户端</button>
        页面新增一套。
      </div>

      <ul v-else class="run-list">
        <li
          v-for="item in roleCandidates"
          :key="item.profileId"
          class="run-item"
          :class="{ 'is-disabled': !item.runnable, 'is-checked': selected.includes(item.profileId) }"
          @click="toggle(item)"
        >
          <n-checkbox
            :checked="selected.includes(item.profileId)"
            :disabled="!item.runnable"
            @click.stop
            @update:checked="() => toggle(item)"
          />
          <div class="run-item__body">
            <div class="run-item__title">
              <span>{{ item.name }}</span>
              <n-tag v-if="item.running" size="tiny" round :bordered="false" type="success">
                运行中 · PID {{ item.pid }}
              </n-tag>
              <n-tag v-if="!item.configExists" size="tiny" round :bordered="false" type="warning">
                配置缺失
              </n-tag>
            </div>
            <p class="run-item__path mono" :title="item.configPath">{{ item.configPath || "—" }}</p>
            <p v-if="item.hint" class="run-item__hint">{{ item.hint }}</p>
          </div>
        </li>
      </ul>

      <n-alert v-if="errors.length" type="error" :bordered="false" class="run-modal__alert">
        <ul class="run-modal__errors">
          <li v-for="item in errors" :key="item">{{ item }}</li>
        </ul>
      </n-alert>

      <!-- 启动失败：一句结论 + 一个日志框，改完可直接重试 -->
      <div v-if="failures.length" class="run-fails">
        <p class="run-fails__title">有 {{ failures.length }} 个没启动成功</p>
        <div v-for="(item, index) in failures" :key="index" class="run-fail">
          <div class="run-fail__head">
            <n-tag size="tiny" round :bordered="false" type="error">
              {{ item.role === "frps" ? "服务端" : "客户端" }}
            </n-tag>
            <span class="run-fail__name">{{ item.profileName }}</span>
            <n-button v-if="item.instanceId" size="tiny" quaternary @click="emit('view-log', item)">
              <template #icon><app-icon name="terminal" :size="13" /></template>
              完整日志
            </n-button>
          </div>
          <p class="run-fail__msg">{{ item.message }}</p>
          <log-console
            v-if="item.logTail"
            :text="item.logTail"
            max-height="180px"
          />
        </div>
      </div>
    </div>

    <template #footer>
      <div class="run-modal__footer">
        <n-button quaternary :disabled="starting" @click="emit('update:show', false)">取消</n-button>
        <n-button
          type="primary"
          strong
          :loading="starting"
          :disabled="!selected.length"
          @click="handleStart"
        >
          <template #icon><app-icon name="power" :size="15" /></template>
          启动选中（{{ selected.length }}）
        </n-button>
      </div>
    </template>
  </n-modal>
</template>

<style scoped>
.run-modal {
  display: flex;
  flex-direction: column;
  gap: var(--sp-3);
}

.run-modal__head {
  display: flex;
  align-items: flex-start;
  gap: var(--sp-3);
}

.run-modal__icon {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  border-radius: var(--r-sm);
  background: var(--c-brand-050);
  color: var(--c-brand-600);
  flex: 0 0 auto;
}

.run-modal__head h2 {
  font-size: var(--fs-md);
  font-weight: 650;
  color: var(--c-ink-900);
}

.run-modal__head p {
  margin-top: 2px;
  font-size: var(--fs-xs);
  line-height: 1.6;
  color: var(--c-text-muted);
}

.run-modal__roles {
  align-self: flex-start;
}

.run-modal__bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

.run-modal__count {
  font-variant-numeric: tabular-nums;
}

.run-modal__hint,
.run-modal__empty {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

.run-modal__empty .link {
  border: 0;
  padding: 0;
  background: none;
  color: var(--c-brand-600);
  cursor: pointer;
  font-size: inherit;
}

.run-list {
  display: flex;
  flex-direction: column;
  gap: var(--sp-2);
  max-height: 320px;
  overflow: auto;
}

.run-item {
  display: flex;
  align-items: flex-start;
  gap: var(--sp-2);
  padding: var(--sp-2) var(--sp-3);
  border: 1px solid var(--c-border);
  border-radius: var(--r-sm);
  background: var(--c-surface);
  cursor: pointer;
  transition: border-color 0.15s ease, background 0.15s ease;
}

.run-item:hover {
  border-color: var(--c-brand-200, var(--c-border));
}

.run-item.is-checked {
  border-color: var(--c-brand-400, var(--c-brand-600));
  background: var(--c-brand-050);
}

.run-item.is-disabled {
  cursor: not-allowed;
  opacity: 0.68;
}

.run-item__body {
  min-width: 0;
  flex: 1 1 auto;
}

.run-item__title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: var(--fs-sm);
  font-weight: 550;
  color: var(--c-ink-900);
}

.run-item__path {
  margin-top: 2px;
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.run-item__hint {
  margin-top: 2px;
  font-size: var(--fs-xs);
  color: var(--c-warning-ink, #b4690e);
}

.run-modal__alert {
  border-radius: var(--r-sm);
  font-size: var(--fs-xs);
}

.run-modal__errors {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding-left: var(--sp-3);
  list-style: disc;
  white-space: pre-wrap;
  word-break: break-word;
}

/* ==================== 启动失败：结论 + 日志框 ==================== */
.run-fails {
  display: flex;
  flex-direction: column;
  gap: var(--sp-2);
  max-height: 320px;
  overflow: auto;
}

.run-fails__title {
  font-size: var(--fs-xs);
  font-weight: 600;
  color: var(--c-danger, #c92a2a);
}

.run-fail {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: var(--sp-2) var(--sp-3);
  border: 1px solid var(--c-border);
  border-left: 3px solid var(--c-danger, #c92a2a);
  border-radius: var(--r-sm);
  background: var(--c-surface-soft);
}

.run-fail__head {
  display: flex;
  align-items: center;
  gap: 6px;
}

.run-fail__name {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--fs-xs);
  font-weight: 550;
  color: var(--c-ink-900);
}

.run-fail__msg {
  font-size: var(--fs-xs);
  line-height: 1.6;
  color: var(--c-text);
  word-break: break-word;
}

.run-modal__footer {
  display: flex;
  justify-content: flex-end;
  gap: var(--sp-2);
}

.mono {
  font-family: var(--font-mono);
}
</style>
