<script setup lang="ts">
import { computed, reactive, ref, shallowRef } from 'vue'
import { useRouter } from 'vue-router'
import { showConfirmDialog, showSuccessToast, showToast } from 'vant'
import { errorMessage, isApiError, tenantApi, type DailyPayBatchResult, type DailyPayRoster, type DailyPayRow } from '@shitu/api-client'
import { IconBanknote, IconCircleExclamationPoint, IconLock, IconX } from '@shitu/ui-icons'
import { fmtTime, fmtYuan, parseLocal, startOfDay, ymd } from '@/utils/time'

/**
 * 日结发放登记（D-68）：选日期 → 勾人（可全选）→ 填每人金额（先填统一金额，个别人再单独改）→ 一次提交。
 * 每个人都写明这天的状态（在岗 / 请假 / 旷工）和要留意的异常（已离职、已申请离职、本月请假旷工多），
 * 旷工、请假、已登记的人勾不上，防止把钱记给不在岗的人。平台不代发，这里只登记线下已经发出去的工钱。
 */
const router = useRouter()
const date = ref(startOfDay())
const roster = shallowRef<DailyPayRoster | null>(null)
const loading = ref(false)
const loadError = ref('')
const forbidden = ref(false)
const refreshing = ref(false)
/** 只看日结岗位的人 / 全部在职的人 */
const onlyDaily = ref(true)
const picked = shallowRef(new Set<string>())
/** 每人金额（字符串，原样保留输入） */
const amounts = reactive<Record<string, string>>({})
const unified = ref('')
const remark = ref('')
const saving = ref(false)
const submitError = ref('')
const result = shallowRef<DailyPayBatchResult | null>(null)
const resultShow = ref(false)
const calShow = ref(false)
let seq = 0

const today = computed(() => startOfDay())
const minDate = computed(() => parseLocal(roster.value?.minDate) ?? today.value)
const maxAmount = computed(() => roster.value?.maxAmount ?? 2000)
const md = (d: Date) => `${d.getMonth() + 1}月${d.getDate()}日`
const dateText = computed(() => (date.value.getTime() === today.value.getTime() ? `今天（${md(date.value)}）` : md(date.value)))

async function load() {
  const my = ++seq
  loading.value = true
  loadError.value = ''
  try {
    const r = await tenantApi.dailyPayRoster(ymd(date.value))
    if (my !== seq) return
    roster.value = r
    if (!r.rows.some((x) => x.dailyJob)) onlyDaily.value = false
    picked.value = new Set()
  } catch (e) {
    if (my !== seq) return
    if (isApiError(e) && e.status === 403) forbidden.value = true
    else loadError.value = errorMessage(e, '加载失败')
  } finally {
    if (my === seq) {
      loading.value = false
      refreshing.value = false
    }
  }
}
void load()

const all = computed(() => roster.value?.rows ?? [])
const dailyCount = computed(() => all.value.filter((r) => r.dailyJob).length)
const rows = computed(() => (onlyDaily.value ? all.value.filter((r) => r.dailyJob) : all.value))
const payable = (r: DailyPayRow) => !r.blockReason && !r.payId
const payableRows = computed(() => rows.value.filter(payable))
const allPicked = computed(() => payableRows.value.length > 0 && payableRows.value.every((r) => picked.value.has(r.employmentId)))
const paidRows = computed(() => all.value.filter((r) => r.payId))
const paidTotal = computed(() => paidRows.value.reduce((s, r) => s + Number(r.paidAmount ?? 0), 0))

const STATE: Record<DailyPayRow['state'], { text: string; cls: string }> = {
  ON_DUTY: { text: '在岗', cls: 'status-tag--success' },
  LEAVE: { text: '请假', cls: 'status-tag--warning' },
  ABSENT: { text: '旷工', cls: 'status-tag--danger' },
}

function toggle(r: DailyPayRow) {
  if (!payable(r)) return void showToast(r.payId ? '这天已经登记过了' : `${r.blockReason}，不能登记`)
  const s = new Set(picked.value)
  if (s.has(r.employmentId)) s.delete(r.employmentId)
  else {
    s.add(r.employmentId)
    if (!amounts[r.employmentId] && unified.value) amounts[r.employmentId] = unified.value
  }
  picked.value = s
}
function toggleAll() {
  const s = new Set(picked.value)
  if (allPicked.value) payableRows.value.forEach((r) => s.delete(r.employmentId))
  else
    payableRows.value.forEach((r) => {
      s.add(r.employmentId)
      if (!amounts[r.employmentId] && unified.value) amounts[r.employmentId] = unified.value
    })
  picked.value = s
}
/** 统一金额：填给所有已勾选的人（单独改过的也一起覆盖，按钮上写明了） */
function applyUnified() {
  if (!validAmount(unified.value)) return void showToast(`金额要大于 0、不超过 ${maxAmount.value} 元`)
  picked.value.forEach((id) => (amounts[id] = unified.value))
  showToast(picked.value.size ? `已给 ${picked.value.size} 人填上 ${unified.value} 元` : '勾选的人会自动填上这个金额')
}
function validAmount(v: string | undefined) {
  if (!v || !/^\d+(\.\d{1,2})?$/.test(v.trim())) return false
  const n = Number(v)
  return n > 0 && n <= maxAmount.value
}
const pickedRows = computed(() => all.value.filter((r) => picked.value.has(r.employmentId)))
const missing = computed(() => pickedRows.value.filter((r) => !validAmount(amounts[r.employmentId])))
const total = computed(() => pickedRows.value.reduce((s, r) => s + (validAmount(amounts[r.employmentId]) ? Number(amounts[r.employmentId]) : 0), 0))
/** 提交那一刻的名单，结果页用名字说明谁没登记上 */
let names = new Map<string, string>()
const nameOf = (id: string) => names.get(id) ?? id

async function submit() {
  if (saving.value || !pickedRows.value.length) return
  if (missing.value.length) return void showToast(`${missing.value[0].name} 等 ${missing.value.length} 人还没填对金额`)
  const list = pickedRows.value
  const risky = list.filter((r) => r.warnings.length)
  try {
    await showConfirmDialog({
      title: `给 ${list.length} 人登记日结工钱`,
      message:
        `${dateText.value} 的工钱，合计 ${fmtYuan(total.value)}。\n` +
        (risky.length ? `\n请留意：\n${risky.slice(0, 5).map((r) => `· ${r.name}：${r.warnings.join('，')}`).join('\n')}${risky.length > 5 ? `\n· 还有 ${risky.length - 5} 人` : ''}\n` : '') +
        '\n登记后本人会马上收到通知，并能在手机上查到这笔钱。平台不代发，请确认钱已经发到本人手里。登记错了 24 小时内可以撤销。',
      messageAlign: 'left',
      confirmButtonText: '确认已发放',
    })
  } catch {
    return
  }
  saving.value = true
  submitError.value = ''
  names = new Map(list.map((r) => [r.employmentId, r.employeeNo ? `${r.name}（${r.employeeNo}）` : r.name]))
  try {
    const r = await tenantApi.dailyPayBatch(ymd(date.value), list.map((x) => ({ employmentId: x.employmentId, amount: Number(amounts[x.employmentId]) })), remark.value.trim() || undefined)
    list.forEach((x) => delete amounts[x.employmentId])
    if (r.skipped.length) {
      result.value = r
      resultShow.value = true
    } else {
      showSuccessToast(`已登记 ${r.paid} 人`)
    }
    await load()
  } catch (e) {
    submitError.value = errorMessage(e, '登记失败，请稍后重试')
    showToast(submitError.value)
  } finally {
    saving.value = false
  }
}

// ---------- 撤销 ----------
const voidRow = shallowRef<DailyPayRow | null>(null)
const voidShow = ref(false)
const voidReason = ref('')
const voiding = ref(false)
function openVoid(r: DailyPayRow) {
  voidRow.value = r
  voidReason.value = ''
  voidShow.value = true
}
async function doVoid() {
  const r = voidRow.value
  if (!r?.payId || voiding.value) return
  if (!voidReason.value.trim()) return void showToast('请写明撤销原因')
  voiding.value = true
  try {
    await tenantApi.voidDailyPay(r.payId, voidReason.value.trim())
    showSuccessToast('已撤销')
    voidShow.value = false
    await load()
  } catch (e) {
    showToast(errorMessage(e, '撤销失败，请稍后重试'))
  } finally {
    voiding.value = false
  }
}

function onDate(v: Date | Date[]) {
  date.value = startOfDay(Array.isArray(v) ? v[0] : v)
  calShow.value = false
  void load()
}
function back() {
  if (window.history.state?.back) router.back()
  else void router.replace('/')
}
</script>

<template>
  <div class="dp">
    <van-nav-bar title="日结发放" left-arrow safe-area-inset-top fixed placeholder z-index="30" @click-left="back" />
    <div v-if="forbidden" class="state-block">
      <IconLock :size="48" />
      <p class="state-block-t">暂无日结发放权限</p>
      <p class="state-block-d">只有驻场和项目经理可以登记日结工钱</p>
    </div>
    <van-pull-refresh v-else v-model="refreshing" class="pr" @refresh="load">
      <div class="pad stack">
        <section class="acard top">
          <button type="button" class="date" data-testid="dp-date" @click="calShow = true">
            <span>发哪天的工钱</span><b>{{ dateText }}</b><i>换一天</i>
          </button>
          <label class="uni">
            <span>每人发多少（元）</span>
            <input v-model.trim="unified" type="text" inputmode="decimal" maxlength="8" placeholder="如 180" class="uni-in" data-testid="dp-unified" @keydown.enter="applyUnified" />
          </label>
          <van-button plain type="primary" block :disabled="!unified" @click="applyUnified">{{ picked.size ? `给已选的 ${picked.size} 人都填这个金额` : '先填金额，再勾人' }}</van-button>
          <p class="hint">金额不一样的，勾选后在名字下面单独改。每人每天最多 {{ maxAmount }} 元。</p>
        </section>

        <p v-if="paidRows.length" class="note" role="status">这天已登记 <b>{{ paidRows.length }}</b> 人，合计 <b>{{ fmtYuan(paidTotal) }}</b>。</p>

        <div v-if="loadError && !roster" class="acard state-block">
          <IconCircleExclamationPoint :size="48" />
          <p class="state-block-t">{{ loadError }}</p>
          <van-button type="primary" @click="load">重新加载</van-button>
        </div>
        <div v-else-if="loading && !roster" class="page-state"><van-loading size="28" vertical>加载中…</van-loading></div>
        <template v-else>
          <div class="bar">
            <div v-if="dailyCount && dailyCount < all.length" class="seg" role="tablist">
              <button type="button" role="tab" :aria-selected="onlyDaily" :class="{ on: onlyDaily }" @click="onlyDaily = true">日结岗位 {{ dailyCount }} 人</button>
              <button type="button" role="tab" :aria-selected="!onlyDaily" :class="{ on: !onlyDaily }" @click="onlyDaily = false">全部 {{ all.length }} 人</button>
            </div>
            <span v-else class="bar-n">这天在职 {{ all.length }} 人</span>
            <button v-if="payableRows.length" type="button" class="all" data-testid="dp-all" @click="toggleAll">{{ allPicked ? '取消全选' : `全选能发的 ${payableRows.length} 人` }}</button>
          </div>

          <article
            v-for="r in rows"
            :key="r.employmentId"
            class="acard item"
            :class="{ 'item--on': picked.has(r.employmentId), 'item--off': !payable(r) }"
            :data-testid="`dp-row-${r.employeeNo ?? r.employmentId}`"
          >
            <div class="item-hd row-hd" role="button" tabindex="0" :aria-pressed="picked.has(r.employmentId)" :aria-disabled="!payable(r)" @click="toggle(r)" @keydown.enter="toggle(r)" @keydown.space.prevent="toggle(r)">
              <van-checkbox :model-value="picked.has(r.employmentId)" :disabled="!payable(r)" shape="square" class="ck" aria-hidden="true" tabindex="-1" />
              <h3>{{ r.name }}<span v-if="r.employeeNo" class="no">{{ r.employeeNo }}</span></h3>
              <span class="status-tag" :class="STATE[r.state].cls">{{ STATE[r.state].text }}</span>
            </div>
            <p class="item-sub">{{ r.jobTitle ?? '—' }} · {{ r.projectName }}<template v-if="r.dailyJob"> · 日结</template></p>
            <p v-for="w in r.warnings" :key="w" class="warnline"><IconCircleExclamationPoint :size="16" />{{ w }}</p>
            <p v-if="r.blockReason" class="blockline">{{ r.blockReason }}，不能登记</p>
            <div v-if="r.payId" class="paid">
              <span>已登记 <b>{{ fmtYuan(r.paidAmount) }}</b><template v-if="r.paidByName"> · {{ r.paidByName }}</template> {{ fmtTime(r.paidAt) }}</span>
              <button v-if="r.canVoid" type="button" class="void" @click="openVoid(r)">撤销</button>
            </div>
            <label v-else-if="picked.has(r.employmentId)" class="amt">
              <span>发给他（元）</span>
              <input v-model.trim="amounts[r.employmentId]" type="text" inputmode="decimal" maxlength="8" placeholder="金额" class="amt-in" :class="{ bad: amounts[r.employmentId] && !validAmount(amounts[r.employmentId]) }" :aria-label="`${r.name} 的金额`" />
            </label>
          </article>

          <div v-if="!rows.length" class="acard state-block">
            <IconBanknote :size="48" />
            <p class="state-block-t">{{ all.length ? '这天没有日结岗位的人' : '这天没有在职的人' }}</p>
            <p class="state-block-d">{{ all.length ? '点下面看全部在职的人' : '换一天看看，或者下拉刷新' }}</p>
            <van-button v-if="all.length" type="primary" @click="onlyDaily = false">看全部 {{ all.length }} 人</van-button>
            <van-button v-else type="primary" @click="calShow = true">换一天</van-button>
          </div>
        </template>
      </div>
    </van-pull-refresh>

    <div v-if="picked.size" class="bbar">
      <van-field v-model="remark" maxlength="100" placeholder="备注（选填），如：夜班" class="bbar-remark" />
      <p v-if="submitError" class="err" role="status">没有登记成功：{{ submitError }}</p>
      <div class="bbar-row">
        <span class="bbar-n">已选 <b>{{ picked.size }}</b> 人<br />合计 <b>{{ fmtYuan(total) }}</b></span>
        <van-button type="primary" size="large" class="bbar-go" :loading="saving" loading-text="提交中…" data-testid="dp-submit" @click="submit">登记发放</van-button>
      </div>
    </div>

    <van-calendar v-model:show="calShow" title="发哪天的工钱" teleport="body" :min-date="minDate" :max-date="today" :default-date="date" color="var(--primary)" confirm-text="选好了" safe-area-inset-bottom @confirm="onDate" />

    <van-popup v-model:show="resultShow" position="bottom" round teleport="body" safe-area-inset-bottom class="sheet">
      <div class="sheet-hd">
        <h3>登记结果</h3>
        <button type="button" class="x" aria-label="关闭" @click="resultShow = false"><IconX :size="20" /></button>
      </div>
      <template v-if="result">
        <p class="res-t">已登记 {{ result.paid }} 人（{{ fmtYuan(result.total) }}），有 {{ result.skipped.length }} 人没登记上</p>
        <div class="recs">
          <div v-for="s in result.skipped" :key="s.employmentId" class="rec"><b>{{ nameOf(s.employmentId) }}</b><span>{{ s.reason }}</span></div>
        </div>
        <van-button block type="primary" size="large" class="sheet-ok" @click="resultShow = false">知道了</van-button>
      </template>
    </van-popup>

    <van-popup v-model:show="voidShow" position="bottom" round teleport="body" safe-area-inset-bottom class="sheet">
      <div class="sheet-hd">
        <h3>撤销这笔登记</h3>
        <button type="button" class="x" aria-label="关闭" @click="voidShow = false"><IconX :size="20" /></button>
      </div>
      <p v-if="voidRow" class="res-d">{{ voidRow.name }} · {{ dateText }} · {{ fmtYuan(voidRow.paidAmount) }}。撤销后本人会收到通知，这天可以重新登记。</p>
      <van-field v-model="voidReason" label="原因" required maxlength="100" placeholder="如：金额填错" />
      <van-button block type="danger" size="large" class="sheet-ok" :loading="voiding" loading-text="撤销中…" @click="doVoid">确认撤销</van-button>
    </van-popup>
  </div>
</template>

<style scoped>
.dp { min-height: 100vh; }
.pr { min-height: calc(100vh - 60px); }
.dp:has(.bbar) .pr { padding-bottom: calc(190px + env(safe-area-inset-bottom)); }
.top { display: grid; gap: var(--space-3); }
.date { display: flex; align-items: baseline; gap: var(--space-2); min-height: 44px; padding: 0; border: 0; background: none; text-align: left; }
.date span { font-size: var(--font-size-aux); color: var(--text-3); }
.date b { flex: 1; font-size: var(--font-size-section); font-weight: var(--font-weight-semibold); color: var(--text-1); }
.date i { font-style: normal; font-size: var(--font-size-body); color: var(--primary-text); }
.uni { display: grid; gap: var(--space-2); }
.uni span, .amt span { font-size: var(--font-size-body); color: var(--text-2); }
.uni-in { box-sizing: border-box; width: 100%; height: 64px; padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-control); background: var(--bg-card); font-size: 32px; font-weight: var(--font-weight-semibold); color: var(--text-1); }
.uni-in:focus, .amt-in:focus { border-color: var(--primary); outline: none; }
.hint { font-size: var(--font-size-aux); line-height: 20px; color: var(--text-3); }
.bar { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); min-height: 44px; }
.bar-n { font-size: var(--font-size-body); color: var(--text-2); }
.seg { display: flex; padding: 2px; border-radius: var(--radius-control); background: var(--bg-fill); }
.seg button { min-height: 40px; padding: 0 var(--space-3); border: 0; border-radius: var(--radius-control); background: none; font-size: var(--font-size-aux); color: var(--text-2); }
.seg button.on { background: var(--bg-card); font-weight: var(--font-weight-medium); color: var(--primary-text); }
.all { flex: none; min-height: 44px; padding: 0; border: 0; background: none; font-size: var(--font-size-body); font-weight: var(--font-weight-medium); color: var(--primary-text); }
.item--on { outline: 2px solid var(--primary); outline-offset: -2px; }
.item--off .row-hd h3 { color: var(--text-2); }
.row-hd { align-items: center; min-height: 44px; cursor: pointer; }
.row-hd h3 { flex: 1; }
.ck { flex: none; pointer-events: none; }
.no { margin-left: var(--space-2); font-family: var(--font-mono); font-size: var(--font-size-aux); font-weight: var(--font-weight-regular); color: var(--text-3); }
.warnline { display: flex; align-items: center; gap: var(--space-1); margin-top: var(--space-2); font-size: var(--font-size-body); font-weight: var(--font-weight-medium); line-height: 22px; color: var(--warning-text); }
.blockline { margin-top: var(--space-2); font-size: var(--font-size-body); line-height: 22px; color: var(--danger-text); }
.paid { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); margin-top: var(--space-2); padding-top: var(--space-2); border-top: 1px solid var(--divider); font-size: var(--font-size-body); color: var(--text-2); }
.paid b { font-weight: var(--font-weight-semibold); color: var(--success-text); }
.void { flex: none; min-width: 44px; min-height: 44px; padding: 0; border: 0; background: none; font-size: var(--font-size-body); color: var(--danger-text); }
.amt { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); margin-top: var(--space-3); padding-top: var(--space-3); border-top: 1px solid var(--divider); }
.amt-in { box-sizing: border-box; width: 160px; height: 52px; padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-control); background: var(--bg-card); font-size: 24px; font-weight: var(--font-weight-semibold); text-align: right; color: var(--text-1); }
.amt-in.bad { border-color: var(--danger-solid); color: var(--danger-text); }
.bbar { position: fixed; left: 0; right: 0; bottom: 0; z-index: 25; padding: var(--space-2) var(--space-4) calc(var(--space-3) + env(safe-area-inset-bottom)); background: var(--bg-card); border-top: 1px solid var(--divider); }
.bbar-remark { padding-left: 0; padding-right: 0; }
.bbar-row { display: flex; align-items: center; gap: var(--space-3); margin-top: var(--space-2); }
.bbar-n { flex: none; font-size: var(--font-size-aux); line-height: 22px; color: var(--text-2); }
.bbar-n b { font-size: var(--font-size-section); font-weight: var(--font-weight-semibold); color: var(--text-1); }
.bbar-go { flex: 1; }
.err { margin-top: var(--space-1); font-size: var(--font-size-aux); color: var(--danger-text); }
.sheet { padding: var(--space-3) var(--space-4) var(--space-4); max-height: 80vh; overflow-y: auto; box-sizing: border-box; background: var(--bg-page); }
.sheet-hd { display: flex; align-items: center; justify-content: space-between; }
.sheet-hd h3 { font-size: var(--font-size-section); font-weight: var(--font-weight-semibold); color: var(--text-1); }
.x { width: 44px; height: 44px; display: grid; place-items: center; margin-right: calc(var(--space-3) * -1); padding: 0; border: 0; background: none; color: var(--text-3); }
.res-t { margin: var(--space-2) 0 var(--space-3); font-size: var(--font-size-body); font-weight: var(--font-weight-medium); line-height: 22px; color: var(--warning-text); }
.res-d { margin: var(--space-2) 0 var(--space-3); font-size: var(--font-size-body); line-height: 22px; color: var(--text-2); }
.recs { max-height: 46vh; overflow-y: auto; background: var(--bg-card); border-radius: var(--radius-card); }
.rec { padding: var(--space-3) var(--space-card); border-bottom: 1px solid var(--divider); }
.rec:last-child { border-bottom: 0; }
.rec b { display: block; font-size: var(--font-size-body); font-weight: var(--font-weight-medium); color: var(--text-1); }
.rec span { display: block; margin-top: 2px; font-size: var(--font-size-aux); color: var(--text-3); }
.sheet-ok { margin-top: var(--space-4); }
</style>
