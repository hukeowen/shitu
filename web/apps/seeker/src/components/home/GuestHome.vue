<script setup lang="ts">
import { useRouter } from 'vue-router'
import { BrandMark, IconChevronRight } from '@shitu/ui-icons'
import QuadGrid from '@/components/QuadGrid.vue'
import type { QuadItem } from '@/components/quad'
import { useChannelStore } from '@/stores/channel'
import { useGuideStore } from '@/stores/guide'

/**
 * S-02 游客首页（C-102）：只放「马上找活」和几条好处，不展示岗位，也不解释平台规则（D-75）。
 * D-62 先答题后登录：「开始匹配」/ AI 问薪直接进答题，答完先看预览，满意再登录；其余需要登录的入口仍弹 S-03（C-103）。
 */
const router = useRouter()
const channel = useChannelStore()
const guide = useGuideStore()

const quad: QuadItem[] = [
  { key: 'match', title: 'AI 问薪', desc: '点几下，看看有哪些活' },
  { key: 'reports', title: '我的报名', desc: '面试、入职到哪一步了' },
  { key: 'advance', title: '薪资预支', desc: '干满 7 天能先支工资' },
  { key: 'contracts', title: '电子合同', desc: '手机上签，随时能看' },
]

/** 只说对工友的好处，不讲平台怎么运转（产品约束指令：不要让用户去理解系统逻辑） */
const perks = [
  { k: '工资', v: '到手多少，报名前就写清楚' },
  { k: '吃住', v: '包不包吃住，一眼能看到' },
  { k: '预支', v: '干满 7 天，能先支工资' },
  { k: '投诉', v: '说的和实际不一样，一键投诉' },
]

function startMatch() {
  void router.push('/match')
}
function onTap(key?: string) {
  if (key === 'match') {
    startMatch()
    return
  }
  guide.open('/')
}
</script>

<template>
  <div class="guest">
    <header class="home-head">
      <div class="home-brand"><BrandMark :size="24" /><span>蓝职通</span></div>
      <h1>找活儿，上蓝职通</h1>
      <p class="home-sub">不用先登录，1 分钟看看有哪些活</p>
      <button type="button" class="link login" @click="router.push('/login')">已有账号？登录 / 注册<IconChevronRight :size="16" /></button>
    </header>

    <div class="pad stack">
      <button v-if="channel.inviter" type="button" class="tipbar inviter" @click="startMatch">
        <div class="avatar">{{ channel.inviter.slice(0, 1) }}</div>
        <div class="flex1">
          <div class="tipbar-t">{{ channel.inviter }} 邀请你加入蓝职通</div>
          <div class="tipbar-d">注册后由该公司专属顾问 24 小时内跟进</div>
        </div>
        <IconChevronRight :size="20" class="chev" />
      </button>

      <section class="acard lead">
        <h2>有没有适合你的活？</h2>
        <p class="lead-sub">点几下就知道，满意再登录报名</p>
        <van-button type="primary" block data-testid="guest-start" @click="startMatch">马上找活</van-button>
      </section>

      <QuadGrid :items="quad" @tap="(it) => onTap(it.key)" />

      <section class="acard" data-testid="guest-perks">
        <div class="acard-hd"><h4>在这儿找活，放心</h4></div>
        <div class="guar">
          <div v-for="g in perks" :key="g.k" class="guar-i">
            <span class="status-tag status-tag--success">{{ g.k }}</span><span class="flex1">{{ g.v }}</span>
          </div>
        </div>
      </section>

      <p class="foot">平台只帮你找工作，不直接雇佣</p>
    </div>
  </div>
</template>

<style scoped>
.login { margin-top: var(--space-2); min-height: 44px; }
.inviter { width: 100%; align-items: center; border: 0; text-align: left; }
.inviter .avatar { background: var(--bg-card); }
.inviter .chev { margin-top: 0; }
.guar { display: grid; gap: var(--space-3); }
.guar-i { display: flex; gap: var(--space-3); align-items: flex-start; font-size: var(--font-size-body); line-height: 22px; color: var(--text-2); }
.guar-i .status-tag { flex: none; }
.foot { text-align: center; padding: var(--space-1) 0 var(--space-2); font-size: var(--font-size-min); color: var(--text-3); }
</style>
