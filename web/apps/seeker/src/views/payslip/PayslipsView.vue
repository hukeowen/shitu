<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { errorMessage, seekerApi, type MyDailyPay, type Payslip } from '@shitu/api-client'
import { IconChevronRight, IconInfo, IconReceipt, IconTriangleExclamationPoint } from '@shitu/ui-icons'
import AppBar from '@/components/AppBar.vue'
import { fmtDeduct, fmtMonth, fmtYuan } from '@/utils/format'
import { totalDeduct } from '@/utils/payslip'

/**
 * S-41 我的工资（C-701）：按月展示实发；最新一月置顶展示应发 / 扣款 / 实发，预支抵扣单独提醒。
 * 日结的工钱（D-68，驻场每天登记）单独排在最上面：哪天、多少钱、哪家公司登记的。
 */
const router = useRouter()

const list = ref<Payslip[]>([])
const daily = ref<MyDailyPay[]>([])
const DAILY_TOP = 7
const dailyAll = ref(false)
const loading = ref(true)
const loadError = ref('')
const refreshing = ref(false)

async function load() {
  loadError.value = ''
  try {
    const [ps, ds] = await Promise.all([seekerApi.payslips(), seekerApi.dailyPays().catch(() => [] as MyDailyPay[])])
    list.value = [...ps].sort((a, b) => b.payMonth.localeCompare(a.payMonth))
    daily.value = ds
  } catch (e) {
    loadError.value = errorMessage(e, '加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}
void load()
function retry() {
  loading.value = true
  void load()
}
async function onRefresh() {
  await load()
  refreshing.value = false
}

const latest = computed(() => list.value[0] ?? null)
const dailyShown = computed(() => (dailyAll.value ? daily.value : daily.value.slice(0, DAILY_TOP)))
/** 本月已登记的日结合计（撤销的不算） */
const dailyMonth = computed(() => {
  const m = new Date()
  const key = `${m.getFullYear()}-${String(m.getMonth() + 1).padStart(2, '0')}`
  return daily.value.filter((d) => d.status === 'PAID' && d.workDate.startsWith(key)).reduce((s, d) => s + Number(d.amount), 0)
})
const dayText = (v: string) => `${Number(v.slice(5, 7))}月${Number(v.slice(8, 10))}日`
const open = (p: Payslip) => router.push(`/payslips/${p.payslipId}`)
</script>

<template>
  <div class="pays">
    <AppBar title="我的工资" fallback="/me" />

    <van-pull-refresh v-model="refreshing" class="body" @refresh="onRefresh">
      <div v-if="loading" class="page-state"><van-loading size="28" vertical>加载中…</van-loading></div>
      <div v-else-if="loadError" class="state-block">
        <IconTriangleExclamationPoint :size="48" :stroke-width="1.5" />
        <div class="state-block-t">加载失败</div>
        <div class="state-block-d">{{ loadError }}</div>
        <van-button type="primary" @click="retry">重新加载</van-button>
      </div>
      <div v-else-if="!latest && !daily.length" class="state-block">
        <IconReceipt :size="48" :stroke-width="1.5" />
        <div class="state-block-t">还没有工资条</div>
        <div class="state-block-d">劳务公司导入工资表后，每月工资条会在这里展示</div>
        <div class="state-block-d">工资由所属劳务公司核算发放，发薪后可在这里查看明细</div>
        <van-button type="primary" @click="router.push('/work')">看看我的工作</van-button>
      </div>

      <div v-else class="pad stack">
        <section v-if="daily.length" class="acard list" data-testid="daily-pays">
          <div class="acard-hd hd"><h4>日结工钱</h4><span class="aux">本月已记 <b class="money-in">{{ fmtYuan(dailyMonth) }}</b></span></div>
          <div v-for="d in dailyShown" :key="d.payId" class="lrow drow" :class="{ voided: d.status === 'VOIDED' }">
            <span class="lt">
              <b>{{ dayText(d.workDate) }}</b>
              <span>{{ d.companyName }} · {{ d.projectName }}</span>
            </span>
            <span class="rv">
              <b class="money">{{ fmtYuan(d.amount) }}</b>
              <span>{{ d.status === 'VOIDED' ? '已撤销' : '已发' }}</span>
            </span>
          </div>
          <button v-if="daily.length > DAILY_TOP" type="button" class="lrow more-row" @click="dailyAll = !dailyAll">{{ dailyAll ? '收起' : `查看全部 ${daily.length} 笔` }}</button>
          <p class="dnote">驻场老师每发一天工钱就在这里记一笔。没收到钱或金额不对，请尽快找驻场老师核对。</p>
        </section>

        <template v-if="latest">
        <section class="acard">
          <div class="acard-hd"><h4>{{ fmtMonth(latest.payMonth) }}实发工资</h4><span class="status-tag status-tag--success">已出工资条</span></div>
          <div class="sum-amt">{{ fmtYuan(latest.netPay) }}</div>
          <dl class="sum-kv">
            <div class="kv"><dt>应发</dt><dd class="money">{{ fmtYuan(latest.grossPay) }}</dd></div>
            <div class="kv"><dt>扣款合计<template v-if="Number(latest.advanceDeduct) > 0">（含预支）</template></dt><dd class="money">{{ fmtDeduct(totalDeduct(latest), true) }}</dd></div>
            <div class="kv"><dt>其中预支抵扣</dt><dd class="money">{{ fmtDeduct(latest.advanceDeduct, true) }}</dd></div>
          </dl>
        </section>

        <article v-if="Number(latest.advanceDeduct) > 0" class="acard tap" role="button" tabindex="0" @click="open(latest)" @keydown.enter="open(latest)" @keydown.space.prevent="open(latest)">
          <div class="item-hd">
            <h3>预支抵扣</h3>
            <span class="status-tag status-tag--warning">{{ fmtMonth(latest.payMonth) }}</span>
          </div>
          <p class="item-sub">本月工资已自动抵扣薪资预支，无需主动还款，不产生任何利息或手续费</p>
          <dl class="sum-kv">
            <div class="kv"><dt>抵扣金额</dt><dd class="money">{{ fmtDeduct(latest.advanceDeduct, true) }}</dd></div>
          </dl>
          <div class="more"><span class="link">查看明细<IconChevronRight :size="16" /></span></div>
        </article>

        <section class="acard list">
          <div class="acard-hd hd"><h4>历史工资</h4><span class="aux">共 {{ list.length }} 个月</span></div>
          <button v-for="p in list" :key="p.payslipId" type="button" class="lrow" @click="open(p)">
            <span class="lt">
              <b>{{ fmtMonth(p.payMonth) }}</b>
              <span>应发 <b class="money-in">{{ fmtYuan(p.grossPay) }}</b></span>
              <span v-if="Number(p.advanceDeduct) > 0">抵扣预支 <b class="money-in">{{ fmtYuan(p.advanceDeduct) }}</b></span>
            </span>
            <span class="rv">
              <b class="money">{{ fmtYuan(p.netPay) }}</b>
              <span>实发</span>
            </span>
            <IconChevronRight :size="20" class="chev" />
          </button>
        </section>

        </template>

        <section class="tipbar">
          <IconInfo :size="20" />
          <div class="flex1"><div class="tipbar-d first">工资由所属劳务公司核算发放，平台仅展示工资条。对工资有疑问请联系驻场老师，或点开对应月份的工资条提出申诉。</div></div>
        </section>
        <p class="list-end">没有更多了</p>
        <div class="page-bottom-gap"></div>
      </div>
    </van-pull-refresh>
  </div>
</template>

<style scoped>
.pays { min-height: 100vh; --van-loading-spinner-color: var(--primary); }
.body { min-height: 60vh; }
.tap { cursor: pointer; }
.tap:active { background: var(--bg-hover); }
.tap:focus-visible { outline: 2px solid var(--primary); outline-offset: 2px; }
.more { display: flex; justify-content: flex-end; margin-top: var(--space-2); }
.aux { font-size: var(--font-size-aux); color: var(--text-3); }
.list { padding: 0; overflow: hidden; }
.list .hd { padding: var(--space-card) var(--space-card) 0; margin-bottom: var(--space-1); }
.list .lrow { border-left: 0; border-right: 0; border-top: 0; }
.list .lrow:active { background: var(--bg-hover); }
.lt span { display: block; line-height: 20px; font-variant-numeric: tabular-nums; }
.rv { flex: none; text-align: right; }
.rv > b { display: block; font-size: var(--font-size-body); line-height: 22px; }
.rv span { display: block; font-size: var(--font-size-aux); line-height: 20px; color: var(--text-3); }
.tipbar-d.first { margin-top: 0; text-wrap: pretty; }
.drow.voided .money, .drow.voided .lt b { color: var(--text-3); text-decoration: line-through; }
.more-row { justify-content: center; width: 100%; font-size: var(--font-size-body); color: var(--primary-text); }
.dnote { padding: var(--space-3) var(--space-card) var(--space-card); font-size: var(--font-size-aux); line-height: 20px; color: var(--text-3); }
.aux b { font-weight: var(--font-weight-semibold); color: var(--text-1); }
</style>
