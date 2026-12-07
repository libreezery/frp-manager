<script setup>
/**
 * 鉴权页外壳：左侧品牌视觉（渐变 + 光斑 + 特性说明），右侧表单卡片。
 * 登录页与首次初始化页共用，只通过 title / subtitle / 插槽注入内容。
 * 响应式：<960px 收起左侧大图，只保留顶部的品牌横条，表单占满宽度。
 */
import BrandMark from "@/components/common/BrandMark.vue";
import AppIcon from "@/components/common/AppIcon.vue";

defineProps({
  title: { type: String, required: true },
  subtitle: { type: String, default: "" },
  eyebrow: { type: String, default: "FRP MANAGER" },
});

const features = [
  { icon: "server", title: "服务端与客户端统一管理", desc: "frps 与 frpc 实例在同一个面板里配置、启停与查看状态" },
  { icon: "proxy", title: "代理配置可视化", desc: "端口映射与域名规则不再手写 TOML，改完即校验" },
  { icon: "shield", title: "本地优先，数据不出机", desc: "账号与配置存放在本机 SQLite，无云端依赖" },
];
</script>

<template>
  <div class="auth-shell">
    <!-- 左侧品牌区 -->
    <aside class="auth-brand">
      <div class="auth-brand__glow auth-brand__glow--rose" />
      <div class="auth-brand__glow auth-brand__glow--blue" />
      <div class="auth-brand__grid" />

      <div class="auth-brand__inner">
        <div class="auth-brand__logo">
          <BrandMark :size="40" />
          <div class="auth-brand__logo-text">
            <strong>FRP 管理器</strong>
            <span>反向代理 · 统一管理台</span>
          </div>
        </div>

        <h1 class="auth-brand__headline">
          让内网服务<br />
          稳稳地<span class="accent">穿透</span>到公网
        </h1>
        <p class="auth-brand__desc">
          一个面板管住 frps 服务端与 frpc 客户端：配置、代理、运行状态一目了然。
        </p>

        <ul class="auth-brand__features">
          <li v-for="item in features" :key="item.title">
            <span class="feature-icon"><app-icon :name="item.icon" :size="17" /></span>
            <div>
              <p class="feature-title">{{ item.title }}</p>
              <p class="feature-desc">{{ item.desc }}</p>
            </div>
          </li>
        </ul>
      </div>

      <footer class="auth-brand__foot">本地部署 · 单机管理 · v0.1</footer>
    </aside>

    <!-- 右侧表单区 -->
    <main class="auth-panel">
      <div class="auth-panel__mobile-brand">
        <BrandMark :size="30" />
        <strong>FRP 管理器</strong>
      </div>

      <div class="auth-card">
        <p class="auth-card__eyebrow">{{ eyebrow }}</p>
        <h2 class="auth-card__title">{{ title }}</h2>
        <p v-if="subtitle" class="auth-card__subtitle">{{ subtitle }}</p>

        <div class="auth-card__body">
          <slot />
        </div>

        <div v-if="$slots.footer" class="auth-card__footer">
          <slot name="footer" />
        </div>
      </div>

      <p class="auth-panel__tip">遇到问题？请稍后重试，或联系管理员。</p>
    </main>
  </div>
</template>

<style scoped>
.auth-shell {
  display: grid;
  grid-template-columns: minmax(380px, 44%) 1fr;
  min-height: 100vh;
  background: var(--c-bg);
}

/* ==================== 左侧品牌区 ==================== */
.auth-brand {
  position: relative;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  padding: var(--sp-10) var(--sp-10) var(--sp-8);
  background: var(--g-brand);
  color: var(--c-text-inverse);
  isolation: isolate;
}

.auth-brand__glow {
  position: absolute;
  border-radius: 50%;
  filter: blur(60px);
  opacity: 0.55;
  z-index: -1;
}

.auth-brand__glow--rose {
  width: 380px;
  height: 380px;
  right: -120px;
  top: -80px;
  background: radial-gradient(circle, rgba(226, 174, 185, 0.85) 0%, rgba(226, 174, 185, 0) 70%);
}

.auth-brand__glow--blue {
  width: 460px;
  height: 460px;
  left: -160px;
  bottom: -180px;
  background: radial-gradient(circle, rgba(95, 152, 176, 0.9) 0%, rgba(95, 152, 176, 0) 70%);
}

/* 细网格纹理：让大色块不空，又不会抢文字 */
.auth-brand__grid {
  position: absolute;
  inset: 0;
  z-index: -1;
  background-image: linear-gradient(rgba(255, 255, 255, 0.045) 1px, transparent 1px),
    linear-gradient(90deg, rgba(255, 255, 255, 0.045) 1px, transparent 1px);
  background-size: 44px 44px;
  mask-image: linear-gradient(160deg, rgba(0, 0, 0, 0.9), transparent 78%);
}

.auth-brand__inner {
  display: flex;
  flex-direction: column;
  gap: var(--sp-6);
  margin-top: auto;
  margin-bottom: auto;
}

.auth-brand__logo {
  display: flex;
  align-items: center;
  gap: var(--sp-3);
}

.auth-brand__logo-text {
  display: flex;
  flex-direction: column;
  line-height: 1.3;
}

.auth-brand__logo-text strong {
  font-size: var(--fs-lg);
  font-weight: 650;
  letter-spacing: -0.01em;
}

.auth-brand__logo-text span {
  font-size: var(--fs-xs);
  color: var(--c-text-inverse-dim);
  letter-spacing: 0.14em;
  text-transform: uppercase;
}

.auth-brand__headline {
  margin-top: var(--sp-8);
  font-size: clamp(28px, 2.6vw, 40px);
  font-weight: 700;
  line-height: 1.28;
  letter-spacing: -0.02em;
}

.auth-brand__headline .accent {
  position: relative;
  color: #f2ccd4;
}

.auth-brand__headline .accent::after {
  content: "";
  position: absolute;
  left: 0;
  right: 0;
  bottom: 2px;
  height: 6px;
  border-radius: var(--r-pill);
  background: linear-gradient(90deg, rgba(226, 174, 185, 0.55), rgba(226, 174, 185, 0));
}

.auth-brand__desc {
  max-width: 34ch;
  font-size: var(--fs-md);
  color: var(--c-text-inverse-dim);
}

.auth-brand__features {
  display: flex;
  flex-direction: column;
  gap: var(--sp-4);
  margin-top: var(--sp-6);
}

.auth-brand__features li {
  display: flex;
  gap: var(--sp-3);
  align-items: flex-start;
}

.feature-icon {
  display: grid;
  place-items: center;
  width: 32px;
  height: 32px;
  border-radius: var(--r-sm);
  background: rgba(255, 255, 255, 0.1);
  border: 1px solid rgba(255, 255, 255, 0.14);
  color: #e6eef2;
}

.feature-title {
  font-size: var(--fs-base);
  font-weight: 600;
}

.feature-desc {
  font-size: var(--fs-xs);
  line-height: 1.6;
  color: var(--c-text-inverse-dim);
}

.auth-brand__foot {
  margin-top: var(--sp-8);
  font-size: var(--fs-xs);
  letter-spacing: 0.08em;
  color: rgba(185, 200, 207, 0.7);
}

/* ==================== 右侧表单区 ==================== */
.auth-panel {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: var(--sp-5);
  padding: var(--sp-8) var(--sp-6);
  background: radial-gradient(circle at 78% 12%, rgba(226, 174, 185, 0.16), transparent 42%),
    linear-gradient(180deg, #fbfbfa 0%, var(--c-bg) 100%);
}

.auth-panel__mobile-brand {
  display: none;
  align-items: center;
  gap: var(--sp-2);
  font-size: var(--fs-lg);
  font-weight: 650;
}

.auth-card {
  width: 100%;
  max-width: 404px;
  padding: var(--sp-8);
  border-radius: var(--r-xl);
  background: var(--c-surface);
  border: 1px solid var(--c-border);
  box-shadow: var(--shadow-lg);
}

.auth-card__eyebrow {
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.18em;
  color: var(--c-brand-500);
}

.auth-card__title {
  margin-top: var(--sp-2);
  font-size: var(--fs-2xl);
  font-weight: 680;
  letter-spacing: -0.02em;
  color: var(--c-ink-900);
}

.auth-card__subtitle {
  margin-top: var(--sp-2);
  font-size: var(--fs-base);
  color: var(--c-text-secondary);
}

.auth-card__body {
  margin-top: var(--sp-6);
}

.auth-card__footer {
  margin-top: var(--sp-5);
  padding-top: var(--sp-4);
  border-top: 1px dashed var(--c-border);
  font-size: var(--fs-sm);
  color: var(--c-text-secondary);
}

.auth-panel__tip {
  font-size: var(--fs-xs);
  color: var(--c-text-muted);
}

/* ==================== 响应式：平板与手机 ==================== */
@media (max-width: 960px) {
  .auth-shell {
    grid-template-columns: 1fr;
  }

  .auth-brand {
    display: none;
  }

  .auth-panel {
    justify-content: flex-start;
    padding: var(--sp-6) var(--sp-4) var(--sp-8);
  }

  .auth-panel__mobile-brand {
    display: flex;
    margin-bottom: var(--sp-1);
  }

  .auth-card {
    padding: var(--sp-6);
    border-radius: var(--r-lg);
  }

  .auth-card__title {
    font-size: var(--fs-xl);
  }
}
</style>
