<script setup>
/**
 * 提示桥：自己没有 UI，唯一职责是把 n-message-provider 的 useMessage
 * 注册到 util/notify.js，让 ApiUtils 等纯 JS 模块也能弹提示。
 * 必须放在 providers 内部，因此挂在 App.vue。
 */
import { onBeforeUnmount, onMounted } from "vue";
import { useMessage } from "naive-ui";
import { setToastHandler } from "@/util/notify";

const message = useMessage();
let dispose = null;

onMounted(() => {
  dispose = setToastHandler((content, type = "info") => {
    const toast = message[type] || message.info;
    toast(content);
  });
});

onBeforeUnmount(() => {
  if (dispose) {
    dispose();
  }
});
</script>

<template>
  <span class="feedback-bridge" aria-hidden="true" />
</template>

<style scoped>
.feedback-bridge {
  display: none;
}
</style>
