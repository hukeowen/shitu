<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { IconChevronRight } from '@shitu/ui-icons'
import HomeModules, { type HomeRow } from '@/components/home/HomeModules.vue'
import { useChannelStore } from '@/stores/channel'
import { useGuideStore } from '@/stores/guide'

/**
 * S-02 游客首页（D-79）：进来直接是四个模块，没有大商标、广告语和顶部说明。
 * D-62 先答题后登录：「马上找工作」直接进答题，答完先看预览，要报名再登录；另外三个模块要登录，点了弹 S-03。
 * 登录入口只有「已有账号登录」「注册账号」两个，放在模块下面。
 */
const router = useRouter()
const channel = useChannelStore()
const guide = useGuideStore()

const rows: HomeRow[] = [
  { key: 'reports', title: '我的报名', desc: '报名与面试进度' },
  { key: 'advance', title: '薪资预支', tag: '入职后可用', off: true },
  { key: 'contracts', title: '我的合同' },
]
const pool = computed(() => (channel.inviter ? channel.inviter : '蓝职通全平台'))

function startMatch() {
  void router.push('/match')
}
</script>

<template>
  <div class="guest pad stack">
    <HomeModules :pool="pool" :rows="rows" @start="startMatch" @tap="guide.open('/')" />

    <button v-if="channel.inviter" type="button" class="tipbar inviter" @click="startMatch">
      <div class="avatar">{{ channel.inviter.slice(0, 1) }}</div>
      <div class="flex1">
        <div class="tipbar-t">{{ channel.inviter }} 邀请你来找工作</div>
        <div class="tipbar-d">注册后由这家公司的招聘老师 24 小时内联系你</div>
      </div>
      <IconChevronRight :size="20" class="chev" />
    </button>

    <div class="auth">
      <van-button data-testid="go-login" @click="router.push('/login?mode=login')">已有账号登录</van-button>
      <van-button data-testid="go-register" @click="router.push('/login?mode=register')">注册账号</van-button>
    </div>
  </div>
</template>

<style scoped>
.guest { padding-top: calc(var(--space-4) + env(safe-area-inset-top)); }
.auth { display: flex; gap: var(--space-3); }
.auth .van-button { flex: 1; min-height: 48px; font-size: var(--font-size-section); }
.inviter { width: 100%; align-items: center; border: 0; text-align: left; }
.inviter .avatar { background: var(--bg-card); }
.inviter .chev { margin-top: 0; }
</style>
