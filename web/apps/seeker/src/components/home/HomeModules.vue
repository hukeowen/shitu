<script setup lang="ts">
import { IconChevronRight, IconClipboardList, IconFilePenLine, IconLock, IconSparkles, IconWallet } from '@shitu/ui-icons'

/**
 * 首页的四个模块（D-79）：AI 问薪做成最大的一块，下面三行是我的报名、薪资预支、我的合同。
 * 说明文字只放在 AI 问薪这一块；其余三行只有标题和一个当前状态，不堆解释。游客和登录后共用。
 */
export interface HomeRow {
  key: 'reports' | 'advance' | 'contracts'
  title: string
  /** 标题下的一句副文案（只有「我的报名」有） */
  desc?: string
  /** 右边的当前状态，如「待面试」「入职后可用」 */
  tag?: string
  tone?: 'warning' | 'success' | 'info'
  /** 现在用不了：置灰，点了会说原因 */
  off?: boolean
}

defineProps<{
  /** 岗位从哪儿挑：「蓝职通全平台」或某家公司的名字 */
  pool: string
  /** 现在不能找工作（报名锁定、在岗等）：按钮置灰，note 写原因 */
  off?: boolean
  /** 按钮上方的一句提醒（锁定原因 / 上次报名没成的安慰） */
  note?: string
  /** 有上一次的匹配结果：给一个「看上次的结果」 */
  last?: boolean
  rows: HomeRow[]
}>()
const emit = defineEmits<{ start: []; last: []; tap: [row: HomeRow] }>()

const ICONS = { reports: IconClipboardList, advance: IconWallet, contracts: IconFilePenLine }
</script>

<template>
  <div class="mods">
    <section class="acard ask" data-testid="home-ask">
      <div class="ask-hd">
        <IconSparkles :size="28" />
        <div class="flex1">
          <h1>AI 问薪</h1>
          <p class="ask-sub">给你匹配适合你的工作</p>
        </div>
      </div>
      <p v-if="note" class="ask-note" :class="{ warn: off }"><IconLock v-if="off" :size="16" />{{ note }}</p>
      <van-button type="primary" block size="large" class="ask-btn" :class="{ off }" data-testid="home-start" @click="emit('start')">马上找工作</van-button>
      <button v-if="last" type="button" class="link ask-last" @click="emit('last')">看上次的匹配结果<IconChevronRight :size="16" /></button>
      <p class="ask-b">只推3个，先看更合适的，少花时间反复挑</p>
      <ul class="ask-ul">
        <li>回答几个问题，系统按你的情况综合打分，从{{ pool }}在招岗位里挑出最适合你的 3 个。</li>
        <li>岗位多不等于好选，工作看多了也差不多，先看最合适的 3 个更省时间。</li>
        <li>排序不按谁花钱多，按谁更适合你。</li>
        <li>报名后，专属招聘老师 1 对 1 和你对接。</li>
        <li>3 个都不满意，可以放宽条件再匹配，或者让招聘老师人工帮你找。</li>
      </ul>
    </section>

    <section class="acard rows">
      <button v-for="r in rows" :key="r.key" type="button" class="row" :class="{ off: r.off }" :data-testid="`home-${r.key}`" @click="emit('tap', r)">
        <component :is="ICONS[r.key]" :size="24" class="row-ic" />
        <span class="flex1">
          <b>{{ r.title }}</b>
          <span v-if="r.desc" class="row-d">{{ r.desc }}</span>
        </span>
        <span v-if="r.tag" class="status-tag" :class="r.off ? '' : `status-tag--${r.tone ?? 'info'}`">{{ r.tag }}</span>
        <IconChevronRight :size="20" class="row-chev" />
      </button>
    </section>
  </div>
</template>

<style scoped>
.mods { display: grid; gap: var(--space-gap); }
.ask { padding: var(--space-5) var(--space-card); }
.ask-hd { display: flex; gap: var(--space-3); align-items: center; }
.ask-hd > svg { flex: none; color: var(--primary); }
.ask-hd h1 { font-size: 22px; font-weight: var(--font-weight-semibold); line-height: 30px; color: var(--text-1); }
.ask-sub { font-size: var(--font-size-body); line-height: 22px; color: var(--text-2); }
.ask-note { display: flex; gap: var(--space-1); align-items: flex-start; margin-top: var(--space-3); font-size: var(--font-size-body); line-height: 22px; color: var(--text-2); }
.ask-note.warn { color: var(--warning-text); }
.ask-note svg { flex: none; margin-top: 3px; }
.ask-btn { margin-top: var(--space-4); min-height: 52px; font-size: var(--font-size-title); font-weight: var(--font-weight-semibold); }
.ask-btn.off { opacity: .5; }
.ask-last { display: flex; margin: var(--space-2) auto 0; min-height: 44px; }
.ask-b { margin-top: var(--space-4); font-size: var(--font-size-section); font-weight: var(--font-weight-semibold); line-height: 24px; color: var(--text-1); }
.ask-ul { margin-top: var(--space-2); display: grid; gap: var(--space-1); }
.ask-ul li { position: relative; padding-left: var(--space-3); font-size: var(--font-size-aux); line-height: 20px; color: var(--text-3); }
.ask-ul li::before { content: ''; position: absolute; left: 0; top: 8px; width: 4px; height: 4px; border-radius: 50%; background: var(--text-3); }
.rows { padding: 0; overflow: hidden; }
.row { display: flex; align-items: center; gap: var(--space-3); width: 100%; min-height: 64px; padding: var(--space-3) var(--space-card); border: 0; border-bottom: 1px solid var(--divider); background: var(--bg-card); text-align: left; }
.row:last-child { border-bottom: 0; }
.row:active { background: var(--bg-hover); }
.row-ic { flex: none; color: var(--primary); }
.row b { display: block; font-size: var(--font-size-section); font-weight: var(--font-weight-semibold); line-height: 24px; color: var(--text-1); }
.row-d { display: block; font-size: var(--font-size-aux); line-height: 18px; color: var(--text-3); }
.row-chev { flex: none; color: var(--text-3); }
.row.off .row-ic { color: var(--text-3); }
.row.off b { color: var(--text-2); }
</style>
