<script setup>
/**
 * 根组件：只做三件事
 * 1) 注入 naive-ui 主题覆盖与中文语言包（themeOverrides 与 theme.css 同源）
 * 2) 提供 message / dialog 上下文，并挂一个桥让纯 JS 模块也能弹提示
 * 3) 路由视图 + 轻量转场
 */
import { NConfigProvider, NDialogProvider, NMessageProvider, dateZhCN, zhCN } from "naive-ui";
import FeedbackBridge from "@/components/common/FeedbackBridge.vue";
import { naiveThemeOverrides } from "@/styles/naiveTheme";
</script>

<template>
  <n-config-provider
    class="app-root"
    :theme-overrides="naiveThemeOverrides"
    :locale="zhCN"
    :date-locale="dateZhCN"
  >
    <n-message-provider :max="3" :duration="2800" closable placement="top">
      <n-dialog-provider>
        <feedback-bridge />
        <router-view v-slot="{ Component }">
          <transition name="fade-slide" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </n-dialog-provider>
    </n-message-provider>
  </n-config-provider>
</template>

<style>
.app-root {
  height: 100%;
}
</style>
