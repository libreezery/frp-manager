<script setup>
/**
 * 可执行程序上传按钮（系统设置页 frps / frpc 各一个）。
 *
 * 为什么要有它：
 * 1) 原来只能「填路径」或「让后端在本机弹系统对话框」，服务部署在 Linux 服务器 /
 *    无桌面会话时两条路都走不通；
 * 2) 浏览器上传是唯一跨平台的通道，Windows / Linux / macOS 表现一致。
 *
 * 行为约定：
 * - 不限制扩展名（Windows 上也可能需要先传 Linux 版 frps，平台不符客户端只给提醒）；
 * - 上传前按后端返回的 maxMb 做一次本地预检，避免大文件白传；
 * - 上传进度按 onUploadProgress 显示百分比；
 * - 成功后只 emit uploaded(result)，刷新设置与提示由父组件统一处理。
 */
import { computed, ref } from "vue";
import AppIcon from "@/components/common/AppIcon.vue";
import { UploadApi } from "@/util/ApiUtils";
import { settingsState } from "@/util/settingsStore";

const props = defineProps({
  /** frps / frpc */
  role: { type: String, required: true },
});

const emit = defineEmits(["uploaded", "error"]);

const fileInput = ref(null);
const uploading = ref(false);
const percent = ref(0);

/** 后端配置的单文件上限（MB），未取到设置时按 200 */
const maxMb = computed(() => Number(settingsState.data?.exeUploadMaxMb) || 200);

/** 打开浏览器自带的文件选择框 */
function openPicker() {
  if (uploading.value) {
    return;
  }
  fileInput.value?.click();
}

/** 选中文件 → 预检 → 上传 */
async function handleChange(event) {
  const file = event.target.files?.[0];
  event.target.value = "";
  if (!file) {
    return;
  }
  if (file.size === 0) {
    emit("error", "选中的文件是空的，请确认文件完整");
    return;
  }
  if (file.size > maxMb.value * 1024 * 1024) {
    emit("error", `文件超过 ${maxMb.value} MB 上限，frp 可执行文件通常在 20 MB 左右，请确认选对文件`);
    return;
  }
  uploading.value = true;
  percent.value = 0;
  try {
    const result = await UploadApi.exe(
      { role: props.role, file },
      { silent: true, onProgress: (value) => (percent.value = value) }
    );
    emit("uploaded", result);
  } catch (error) {
    emit("error", error?.message || "上传失败");
  } finally {
    uploading.value = false;
    percent.value = 0;
  }
}
</script>

<template>
  <span class="exe-upload">
    <input ref="fileInput" type="file" class="exe-upload__input" @change="handleChange" />
    <n-button secondary :loading="uploading" :disabled="uploading" @click="openPicker">
      <template #icon><app-icon name="upload" :size="15" /></template>
      {{ uploading ? `上传中 ${percent}%` : "上传" }}
    </n-button>
  </span>
</template>

<style scoped>
.exe-upload {
  display: inline-flex;
}

/* 隐藏原生 input，只借用它的选择框与文件对象 */
.exe-upload__input {
  display: none;
}
</style>
