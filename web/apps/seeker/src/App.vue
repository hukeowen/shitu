<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { IconBell, IconHouse, IconUser } from '@shitu/ui-icons'
import SplashScreen from '@/components/SplashScreen.vue'
import GuidePopup from '@/components/GuidePopup.vue'
import { useAuthStore } from '@/stores/auth'
import { useInboxStore } from '@/stores/inbox'

const route = useRoute()
const router = useRouter()
const showTabbar = computed(() => route.meta.tabbar === true)

/** 底部「消息」上的未读数（D-79）：登录后每次回到带底部导航的页面刷新一次 */
const auth = useAuthStore()
const inbox = useInboxStore()
const unread = computed(() => (auth.isLoggedIn && inbox.unread > 0 ? (inbox.unread > 99 ? '99+' : String(inbox.unread)) : undefined))
watch(
  () => [route.path, auth.isLoggedIn] as const,
  () => {
    if (auth.isLoggedIn && route.meta.tabbar) void inbox.refresh()
  },
)

/** S-01 启动页（D-78）：每个会话首次从首页进入时展示，约 2 秒自动进入，点一下直接进 */
const SPLASH_MS = 2000
const SPLASH_KEY = 'shitu.splash'
function splashSeen(): boolean {
  try {
    return sessionStorage.getItem(SPLASH_KEY) === '1'
  } catch {
    return false
  }
}
const ready = ref(false)
const splash = ref(!splashSeen() && location.pathname === '/')

function hideSplash() {
  splash.value = false
  try {
    sessionStorage.setItem(SPLASH_KEY, '1')
  } catch {
    /* ignore */
  }
}

onMounted(async () => {
  const start = Date.now()
  await router.isReady()
  ready.value = true
  if (!splash.value) return
  setTimeout(() => {
    if (splash.value) hideSplash()
  }, Math.max(600, SPLASH_MS - (Date.now() - start)))
})
</script>

<template>
  <router-view v-slot="{ Component }">
    <component :is="Component" />
  </router-view>
  <div v-if="!ready && !splash" class="boot-loading"><van-loading size="28" vertical>加载中…</van-loading></div>
  <van-tabbar v-if="ready && showTabbar" route placeholder safe-area-inset-bottom>
    <van-tabbar-item to="/"><template #icon><IconHouse :size="22" /></template>首页</van-tabbar-item>
    <van-tabbar-item to="/messages" :badge="unread" data-testid="tab-messages"><template #icon><IconBell :size="22" /></template>消息</van-tabbar-item>
    <van-tabbar-item to="/me"><template #icon><IconUser :size="22" /></template>我的</van-tabbar-item>
  </van-tabbar>
  <GuidePopup />
  <transition name="splash-fade">
    <SplashScreen v-if="splash" @enter="hideSplash" />
  </transition>
</template>

<style>
.boot-loading { position: fixed; inset: 0; display: grid; place-items: center; background: var(--bg-page); }
.splash-fade-leave-active { transition: opacity .3s ease; }
.splash-fade-leave-to { opacity: 0; }
</style>
