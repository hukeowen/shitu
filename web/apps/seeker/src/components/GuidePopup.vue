<script setup lang="ts">
import { useRouter } from 'vue-router'
import { IconSparkles } from '@shitu/ui-icons'
import { useChannelStore } from '@/stores/channel'
import { useGuideStore } from '@/stores/guide'

/**
 * S-03 游客引导弹窗（游客点了要登录才能用的功能时弹出）。
 * D-62 先答题后登录：主按钮「先答题，看看有哪些岗位」直接进答题（不用登录）；「登录 / 注册」登录后回到意图页面；「先逛逛」关闭。
 */
const guide = useGuideStore()
const channel = useChannelStore()
const router = useRouter()

function quiz() {
  guide.close()
  void router.push('/match')
}
function login(mode: 'login' | 'register') {
  const redirect = guide.redirect
  guide.close()
  void router.push({ path: '/login', query: redirect && redirect !== '/' ? { mode, redirect } : { mode } })
}
</script>

<template>
  <van-popup v-model:show="guide.visible" round position="bottom" teleport="body" class="guide" :close-on-popstate="true">
    <div class="hd">
      <IconSparkles :size="32" />
      <h3>这个要登录后才能用</h3>
      <p>也可以先不登录，回答几个问题，看看有哪些岗位。</p>
    </div>
    <div v-if="channel.inviter" class="via">
      <div class="avatar">{{ channel.inviter.slice(0, 1) }}</div>
      <div class="flex1">
        <b>你正在通过「{{ channel.inviter }}」进入</b>
        <span>注册后由他们专人帮你找工作</span>
      </div>
    </div>
    <van-button type="primary" block size="large" class="go" @click="quiz">马上找工作</van-button>
    <van-button block size="large" class="later" @click="login('login')">已有账号登录</van-button>
    <van-button block size="large" class="later" @click="login('register')">注册账号</van-button>
  </van-popup>
</template>

<style scoped>
.guide { padding: var(--space-6) var(--space-page) calc(var(--space-4) + env(safe-area-inset-bottom)); }
.hd { text-align: center; }
.hd svg { color: var(--primary); }
.hd h3 { margin-top: var(--space-2); font-size: var(--font-size-title); font-weight: var(--font-weight-semibold); line-height: 26px; color: var(--text-1); }
.hd p { margin-top: var(--space-2); font-size: var(--font-size-body); line-height: 24px; color: var(--text-2); }
.via { display: flex; gap: var(--space-3); align-items: center; margin-top: var(--space-4); padding: var(--space-3) var(--space-4); background: var(--primary-bg); border-radius: var(--radius-card); }
.via .avatar { background: var(--bg-card); }
.via b { display: block; font-size: var(--font-size-body); font-weight: var(--font-weight-semibold); color: var(--text-1); }
.via span { display: block; margin-top: 2px; font-size: var(--font-size-aux); color: var(--text-2); }
.go { margin-top: var(--space-5); }
.later { margin-top: var(--space-3); }
</style>
