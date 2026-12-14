<script setup lang="ts">
import { shNow } from '@/utils/time'
import { computed, ref, shallowRef, watch } from 'vue'
import { showConfirmDialog, showDialog, showSuccessToast, showToast } from 'vant'
import { useRoute, useRouter } from 'vue-router'
import { errorMessage, isApiError, tenantApi, useDict, type AdvanceRow } from '@shitu/api-client'
import { IconChevronRight, IconCircleExclamationPoint, IconLock, IconWallet } from '@shitu/ui-icons'
import ReasonDialog from '@/components/ReasonDialog.vue'
import AdvanceCheckBlock from '@/components/AdvanceCheckBlock.vue'
import { useAuthStore } from '@/stores/auth'
import { ADVANCE_TONE, advanceWording, approveText, canAct, canApprove, canPayout, canReject, checkBlockText, payoutAdvance, reviewAdvance } from '@/utils/advance'
import { fmtTime, fmtYuan } from '@/utils/time'

/**
 * M-11 薪酬预支审批：本人发起 → 驻场初审 → 项目经理终审 → 拨款（驳回退回机会）。
 * 驻场看到待初审（SUBMITTED），项目经理看到待终审（SITE_APPROVED）和待登记拨款（PM_APPROVED，线下转账后登记）；
 * 能否处理完全按后端 allowedActions，文案随角色。
 */
type TabKey = 'todo' | 'all'
const route = useRoute()
const router = useRouter()
const { label } = useDict()
const auth = useAuthStore()
const wording = computed(() => advanceWording(auth.me?.roles))
const tab = ref<TabKey>(route.query.tab === 'all' ? 'all' : 'todo')
watch(tab, (t) => void router.replace({ query: { ...route.query, tab: t === 'all' ? 'all' : undefined } }))

const rows = shallowRef<AdvanceRow[]>([])
const loading = ref(true)
const loadError = ref('')
const forbidden = ref(false)
const refreshing = ref(false)
/** 被后端拒绝的单：按钮置灰、原因留在卡片上，下拉刷新后重新判断 */
const blocked = ref<Record<string, string>>({})

async function load() {
  loadError.value = ''
  try {
    rows.value = await tenantApi.advances()
    blocked.value = {}
  } catch (e) {
    if (isApiError(e) && e.status === 403) forbidden.value = true
    else loadError.value = errorMessage(e, '加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}
void load()
/** 重新加载：先回到加载中，重试期间不闪空状态 */
function reload() {
  loading.value = true
  void load()
}
async function onRefresh() {
  try {
    await load()
  } finally {
    refreshing.value = false
  }
}

const todo = computed(() => rows.value.filter(canAct))
const shown = computed(() => (tab.value === 'todo' ? todo.value : rows.value))
const nowDate = shNow()

/**
 * 批量初审通过（D-71，只给驻场初审）：只包含「没有任何异常提醒」的申请，一次最多 50 笔；
 * 有旷工、离职、欠款等提醒的必须点开单独看。终审和登记拨款不做批量。
 */
const BATCH_MAX = 50
const clean = computed(() =>
  todo.value.filter((a) => a.allowedActions.includes('SITE_APPROVE') && !a.check?.blocking && !(a.check?.warnings ?? []).length && !blocked.value[a.advanceId]).slice(0, BATCH_MAX),
)
const cleanSum = computed(() => clean.value.reduce((s, a) => s + Number(a.amount), 0))
async function approveClean() {
  const list = clean.value
  if (list.length < 2) return
  const names = list.slice(0, 3).map((a) => a.seekerName ?? '—').join('、') + (list.length > 3 ? ` 等 ${list.length} 人` : ` 共 ${list.length} 人`)
  let res: Awaited<ReturnType<typeof tenantApi.batchSiteApproveAdvances>> | null = null
  try {
    await showConfirmDialog({
      title: '一次初审通过',
      message: `${names}，合计 ${fmtYuan(cleanSum.value)}。\n这些申请没有旷工、离职、欠款等异常提醒。初审通过后交给项目经理终审。\n请确认这些人现在都在岗。`,
      confirmButtonText: `通过这 ${list.length} 笔`,
      beforeClose: async (action) => {
        if (action !== 'confirm') return true
        try {
          res = await tenantApi.batchSiteApproveAdvances(list.map((a) => a.advanceId))
          return true
        } catch (e) {
          showToast(errorMessage(e, '操作失败，请稍后重试'))
          return false
        }
      },
    })
  } catch {
    return
  }
  const r = res as Awaited<ReturnType<typeof tenantApi.batchSiteApproveAdvances>> | null
  if (!r) return
  const bad = r.items.filter((i) => !i.ok)
  if (bad.length) {
    const lines = bad.map((i) => `${list.find((a) => a.advanceId === i.advanceId)?.seekerName ?? i.advanceId}：${i.message ?? '没有处理成功'}`)
    void showDialog({ title: `通过 ${r.succeeded} 笔，${bad.length} 笔没通过`, message: lines.join('\n'), messageAlign: 'left', confirmButtonText: '知道了' })
  } else {
    showSuccessToast(`已初审通过 ${r.succeeded} 笔`)
  }
  void load()
}

const dialog = ref<InstanceType<typeof ReasonDialog> | null>(null)
async function review(a: AdvanceRow, approve: boolean) {
  const onRejected = (reason: string) => (blocked.value = { ...blocked.value, [a.advanceId]: `暂时不能${approve ? approveText(a) : '驳回'}：${reason}` })
  if (await reviewAdvance(dialog.value, a, approve, fmtYuan(a.amount), onRejected)) void load()
}
async function payout(a: AdvanceRow) {
  const onRejected = (reason: string) => (blocked.value = { ...blocked.value, [a.advanceId]: `暂时不能登记拨款：${reason}` })
  if (await payoutAdvance(a, fmtYuan(a.amount), onRejected)) void load()
}

function back() {
  if (window.history.state?.back) router.back()
  else void router.replace('/')
}
</script>

<template>
  <div class="adv">
    <van-nav-bar :title="wording.title" left-arrow safe-area-inset-top fixed placeholder z-index="30" @click-left="back" />
    <van-tabs v-model:active="tab" sticky offset-top="44" shrink class="seg-tabs">
      <van-tab name="todo"><template #title>{{ wording.todoTab }}<span v-if="!loading && !loadError && !forbidden" class="n">{{ todo.length }}</span></template></van-tab>
      <van-tab name="all"><template #title>全部记录<span v-if="!loading && !loadError && !forbidden" class="n">{{ rows.length }}</span></template></van-tab>
    </van-tabs>

    <van-pull-refresh v-model="refreshing" class="pr" @refresh="onRefresh">
      <div v-if="loading" class="page-state"><van-loading size="28" vertical>加载中…</van-loading></div>
      <div v-else-if="forbidden" class="state-block">
        <IconLock :size="48" />
        <p class="state-block-t">暂无预支审批权限</p>
        <p class="state-block-d">你的角色暂无预支审批权限</p>
      </div>
      <div v-else-if="loadError" class="state-block">
        <IconCircleExclamationPoint :size="48" />
        <p class="state-block-t">{{ loadError }}</p>
        <p class="state-block-d">请检查网络后重新加载</p>
        <van-button type="primary" @click="reload">重新加载</van-button>
      </div>
      <div v-else class="pad stack">
        <p v-if="tab === 'todo' && todo.length" class="note">
          流程：本人发起 → <component :is="wording.step === 'SITE' ? 'b' : 'span'">驻场初审</component> →
          <component :is="wording.step === 'PM' ? 'b' : 'span'">项目经理终审</component> → 拨款。驳回后本次机会退回给求职者。<template v-if="todo.some(canPayout)">终审通过的，线下转账后在这里登记拨款。</template>
        </p>
        <div v-if="tab === 'todo' && clean.length >= 2" class="bulk" data-testid="adv-bulk">
          <p class="bulk-t">有 <b>{{ clean.length }}</b> 笔没有异常提醒，合计 <b>{{ fmtYuan(cleanSum) }}</b></p>
          <p class="bulk-d">可以一次初审通过；有提醒的请点开单独看。</p>
          <van-button type="primary" block class="bulk-go" data-testid="adv-bulk-go" @click="approveClean">一次通过这 {{ clean.length }} 笔</van-button>
        </div>
        <article v-for="a in shown" :key="a.advanceId" class="acard adv-card">
          <router-link :to="`/advance/${a.advanceId}`" class="head">
            <div class="item-hd">
              <h3>{{ a.seekerName ?? '—' }}</h3>
              <span class="status-tag" :class="ADVANCE_TONE[a.status]">{{ label('AdvanceStatus', a.status) }}</span>
            </div>
            <p class="item-sub">
              <span class="flex1">预支 <b class="money-in">{{ fmtYuan(a.amount) }}</b> · {{ a.projectName ?? '—' }}</span>
              <IconChevronRight :size="16" class="chev" />
            </p>
          </router-link>
          <AdvanceCheckBlock v-if="a.check" :check="a.check" :block-text="canAct(a) ? checkBlockText(a) : ''" compact />
          <dl class="facts">
            <div class="kv"><dt>申请时间</dt><dd>{{ fmtTime(a.createdAt, nowDate) }}</dd></div>
            <div class="kv"><dt>所属月份</dt><dd>{{ a.bizMonth }}</dd></div>
            <div class="kv"><dt>申请单号</dt><dd class="code">{{ a.advanceId }}</dd></div>
          </dl>
          <div v-if="canAct(a)" class="acts">
            <van-button v-if="canReject(a)" plain type="danger" class="act" :disabled="!!blocked[a.advanceId]" @click="review(a, false)">驳回</van-button>
            <van-button v-if="canApprove(a)" type="primary" class="act" :disabled="!!blocked[a.advanceId] || !!checkBlockText(a)" @click="review(a, true)">{{ approveText(a) }}</van-button>
            <van-button v-if="canPayout(a)" type="primary" class="act" :disabled="!!blocked[a.advanceId] || !!checkBlockText(a)" @click="payout(a)">登记拨款</van-button>
          </div>
          <p v-if="blocked[a.advanceId]" class="why" role="status">{{ blocked[a.advanceId] }}</p>
        </article>
        <div v-if="!shown.length" class="state-block">
          <IconWallet :size="48" />
          <p class="state-block-t">{{ tab === 'todo' ? wording.empty : '暂无预支记录' }}</p>
          <p class="state-block-d">下拉可刷新</p>
        </div>
        <p v-else class="list-end">没有更多了</p>
        <div class="page-bottom-gap" />
      </div>
    </van-pull-refresh>
    <ReasonDialog ref="dialog" />
  </div>
</template>

<style scoped>
.adv { min-height: 100vh; }
.n { margin-left: var(--space-1); }
.pr { min-height: calc(100vh - 100px); }
.head { display: block; color: inherit; text-decoration: none; }
.head:focus-visible { outline: 2px solid var(--primary); outline-offset: 2px; border-radius: var(--radius-control); }
.head .item-sub { display: flex; align-items: center; gap: var(--space-2); }
.head .chev { flex: none; color: var(--text-3); }
.facts { margin-top: var(--space-2); }
.code { font-family: var(--font-mono); }
.acts { display: flex; gap: var(--space-2); margin-top: var(--space-3); padding-top: var(--space-3); border-top: 1px solid var(--divider); }
.act { flex: 1; min-width: 0; font-weight: var(--font-weight-medium); }
/* 被后端拒绝的原因：危险文字色、左对齐（和详情通栏、原因弹窗里的同一句一致） */
.bulk { padding: var(--space-3); border: 1px solid var(--primary-line); border-radius: var(--radius-card); background: var(--primary-bg); }
.bulk-t { font-size: var(--font-size-body); line-height: 22px; color: var(--text-1); }
.bulk-d { margin-top: 2px; font-size: var(--font-size-aux); line-height: 20px; color: var(--text-3); }
.bulk-go { margin-top: var(--space-3); font-weight: var(--font-weight-medium); }
.why { margin-top: var(--space-2); font-size: var(--font-size-body); line-height: 22px; color: var(--danger-text); text-align: left; }
</style>
