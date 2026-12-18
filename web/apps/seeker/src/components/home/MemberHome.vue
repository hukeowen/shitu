<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { showConfirmDialog, showToast } from 'vant'
import { errorMessage, seekerApi, type ApplicationStatus, type MyApplication } from '@shitu/api-client'
import { IconChevronRight, IconFilePenLine, IconTriangleExclamationPoint } from '@shitu/ui-icons'
import DeadlineBar from '@/components/DeadlineBar.vue'
import InterviewNoticeCard from '@/components/InterviewNoticeCard.vue'
import HomeModules, { type HomeRow } from '@/components/home/HomeModules.vue'
import { useCountdown } from '@/composables/useCountdown'
import { useJourney } from '@/composables/useJourney'
import { useMatchSession } from '@/composables/useMatchSession'
import { useAuthStore } from '@/stores/auth'
import { useInboxStore } from '@/stores/inbox'
import { formatServerTime, parseServerTime } from '@/utils/time'
import { deadlineCopy } from '@/utils/status'

/**
 * 登录后首页（D-79）：进来直接是四个模块——AI 问薪（最大）、我的报名、薪资预支、我的合同，
 * 不再有称呼、标签、广告语、「还没找到工作」这几排，也没有铃铛（消息在底部导航）。
 * 每个模块右边带一个当前状态（待面试、有合同待签、入职后可用…），不堆说明。
 * 模块下面只在「有事要办、而且有时限」时才出东西：24 小时倒计时、面试通知、待签合同、顾问推荐。没事就什么都不出。
 */
const auth = useAuthStore()
const journey = useJourney()
const inbox = useInboxStore()
const router = useRouter()

const profile = computed(() => auth.profile)
const loading = ref(false)
const loadError = ref('')
const refreshing = ref(false)

async function reload() {
  loading.value = !auth.profile
  loadError.value = ''
  try {
    await auth.loadProfile()
  } catch (e) {
    loadError.value = errorMessage(e, '加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}
// 每次回到首页静默刷新档案（驻场推送 / 释放等会改变状态）与未读数
void reload()
void inbox.refresh()

async function onPullRefresh() {
  await Promise.all([reload(), inbox.refresh()])
  await Promise.all([loadApplication(), loadExtras()])
  refreshing.value = false
}

const status = computed(() => profile.value?.status)
const company = computed(() => profile.value?.boundCompanyName ?? '')
const appliedLock = computed(() => status.value === 'PENDING_INTERVIEW' || status.value === 'PENDING_CONFIRM')
/** 面试已通过、办理入职 / 待签合同：文案与「待面试」区分 */
const onboarding = computed(() => status.value === 'PENDING_CONFIRM')
const employed = computed(() => status.value === 'EMPLOYED')
const matchLocked = computed(() => !!profile.value && !profile.value.canStartMatching)

/** 「看上次的匹配结果」只在确实有上一次结果时展示 */
const { match } = useMatchSession()
const hasLastMatch = computed(() => !matchLocked.value && !employed.value && !!match.outcome)
watch(
  () => !!profile.value && !matchLocked.value && !employed.value,
  (show) => {
    if (show) void match.loadLatest().catch(() => undefined)
  },
  { immediate: true },
)

/** 当前报名（待面试 / 待确权时展示面试通知） */
const ACTIVE: ApplicationStatus[] = ['PENDING_INTERVIEW', 'PENDING_CONFIRM', 'EMPLOYED']
const app = ref<MyApplication | null>(null)
const appLoading = ref(false)
/** 上一次报名刚结束（超时 / 取消 / 面试未通过 / 爽约，7 天内）：AI 问薪那一块给一句安慰 */
const ENDED: ApplicationStatus[] = ['TIMEOUT', 'CANCELLED', 'INTERVIEW_FAILED', 'NO_SHOW']
const lastEnded = ref<MyApplication | null>(null)
/** 在首页上看着倒计时走完（专属跟进期 / 驻场联系超时）：同样给安慰 */
const expiredHere = ref(false)
async function loadApplication() {
  const s = status.value
  if (!s || !ACTIVE.includes(s as ApplicationStatus)) {
    app.value = null
    lastEnded.value = null
    if (s === 'PUBLIC_SEEKING' || s === 'PRIVATE_PENDING') {
      try {
        const list = await seekerApi.myApplications()
        const latest = [...list].sort((a, b) => (parseServerTime(b.createdAt) ?? 0) - (parseServerTime(a.createdAt) ?? 0))[0]
        const endedAt = parseServerTime(latest?.endedAt)
        if (latest && ENDED.includes(latest.status) && endedAt != null && Date.now() - endedAt < 7 * 86400_000) lastEnded.value = latest
      } catch {
        /* 拿不到就不显示安慰语 */
      }
    }
    return
  }
  appLoading.value = true
  try {
    const list = await seekerApi.myApplications()
    app.value = list.find((a) => a.status === s) ?? list.find((a) => ACTIVE.includes(a.status)) ?? null
  } catch {
    app.value = null
  } finally {
    appLoading.value = false
  }
}
watch(status, () => void loadApplication(), { immediate: true })

/** 待确权 → 待签合同；没有进行中的报名 → 顾问推荐 */
async function loadExtras() {
  const s = status.value
  if (!s) return
  const jobs: Promise<unknown>[] = []
  if (s === 'PENDING_CONFIRM') jobs.push(journey.loadPending().catch(() => null))
  if (s !== 'PENDING_INTERVIEW' && s !== 'PENDING_CONFIRM') jobs.push(journey.loadRecs().catch(() => []))
  await Promise.all(jobs)
}
watch(status, () => void loadExtras(), { immediate: true })
const pendingSign = computed(() => (status.value === 'PENDING_CONFIRM' ? journey.pending : null))
const showRecs = computed(() => !appliedLock.value && journey.pendingRecs.length > 0)

// 24h 响应窗口：私域待匹配 = 专属跟进；待面试 = 驻场联系；待确权 = 办理入职
const deadline = computed(() => parseServerTime(profile.value?.responseDeadline))
const cd = useCountdown(deadline, () => {
  expiredHere.value = true
  setTimeout(() => void reload(), 1500)
})

/** 岗位从哪儿挑：私域只在本公司的岗位里挑，照实说 */
const pool = computed(() => {
  const p = profile.value
  if (p?.matchScope === 'OWN_COMPANY' || p?.matchScope === 'INTERNAL_TRANSFER_ONLY') return company.value || '本公司'
  return '蓝职通全平台'
})
/** AI 问薪那一块按钮上方的一句话：锁定原因，或上次没成的安慰 */
const note = computed(() => {
  if (matchLocked.value) {
    if (onboarding.value) return '面试已通过，办理入职期间不能再找别的工作'
    if (appliedLock.value) return '面试结果出来前不能再找别的工作'
    return employed.value ? '你已入职在岗，现在不用找工作' : '现在暂时不能找工作'
  }
  if (employed.value || appliedLock.value) return ''
  const a = lastEnded.value
  if (a?.status === 'TIMEOUT') return `「${a.jobTitle || '上次报名的岗位'}」驻场老师没按时处理，报名已自动取消，不怪你。可以马上再找。`
  if (a) return `「${a.jobTitle || '上次报名的岗位'}」这次没成，别急，可以马上再找。`
  if (expiredHere.value) return '等待时间已经过了，现在可以找全平台的岗位。'
  return ''
})

const rows = computed<HomeRow[]>(() => {
  const s = status.value
  const reports: HomeRow = { key: 'reports', title: '我的报名', desc: '报名与面试进度' }
  if (s === 'PENDING_INTERVIEW') Object.assign(reports, { tag: app.value?.notice ? '有面试通知' : '等驻场联系', tone: 'warning' })
  else if (s === 'PENDING_CONFIRM') Object.assign(reports, { tag: '办理入职中', tone: 'warning' })
  else if (s === 'EMPLOYED') Object.assign(reports, { tag: '已入职', tone: 'success' })
  const advance: HomeRow = employed.value ? { key: 'advance', title: '薪资预支' } : { key: 'advance', title: '薪资预支', tag: '入职后可用', off: true }
  const contracts: HomeRow = { key: 'contracts', title: '我的合同' }
  if (pendingSign.value) Object.assign(contracts, { tag: '有合同待签', tone: 'warning' })
  return [reports, advance, contracts]
})

async function startMatch() {
  if (matchLocked.value) {
    const msg = onboarding.value
      ? '你已通过面试，办理入职期间不能再找别的工作，也不能报名其他岗位。如不想入职，可在「我的报名」里申请取消报名，由驻场老师处理。'
      : appliedLock.value
        ? '面试结果出来前不能再找别的工作，也不能报名其他岗位。如需更换岗位，可在「我的报名」里申请取消报名，驻场老师同意后就可以重新找工作。'
        : employed.value
          ? '你已入职在岗，当前不能找工作。'
          : '当前状态暂不能找工作。'
    try {
      await showConfirmDialog({ title: '现在不能找工作', message: msg, confirmButtonText: appliedLock.value ? '查看我的报名' : '知道了', showCancelButton: appliedLock.value, cancelButtonText: '知道了' })
      if (appliedLock.value) void router.push('/reports')
    } catch {
      /* 关闭 */
    }
    return
  }
  void router.push('/match')
}

function onRow(r: HomeRow) {
  if (r.key === 'reports') return void router.push('/reports')
  if (r.key === 'advance') return r.off ? showToast('入职在岗后可以申请薪资预支') : void router.push('/advance')
  void router.push(pendingSign.value ? '/contracts/sign' : '/contracts')
}

/** 待签合同卡：合同名里已带岗位名时不再重复一行岗位 */
const signJob = computed(() => {
  const c = pendingSign.value
  return c?.jobTitle && !c.title.includes(c.jobTitle) ? c.jobTitle : ''
})
</script>

<template>
  <van-pull-refresh v-model="refreshing" class="member" @refresh="onPullRefresh">
    <div v-if="profile" class="pad stack top">
      <HomeModules :pool="pool" :off="matchLocked" :note="note" :last="hasLastMatch" :rows="rows" @start="startMatch" @last="router.push('/match/result')" @tap="onRow" />

      <!-- 下面只放有时限、要他动手的事；没有就不出 -->
      <!-- 办理入职：合同待签是最要紧的一步 -->
      <template v-if="status === 'PENDING_CONFIRM'">
        <DeadlineBar v-if="cd.active.value" :deadline="profile.responseDeadline" v-bind="deadlineCopy('PENDING_CONFIRM')" />
        <button v-if="pendingSign" type="button" class="acard signc" data-testid="home-sign" @click="router.push('/contracts/sign')">
          <div class="sign-hd">
            <IconFilePenLine :size="24" />
            <div class="flex1">
              <div class="sign-t"><span class="flex1">请签署劳动合同</span><span class="status-tag status-tag--warning">待签署</span></div>
              <div class="t-sm">{{ pendingSign.title }}<template v-if="pendingSign.companyName"> · {{ pendingSign.companyName }}</template></div>
              <div v-if="signJob" class="t-sm">{{ signJob }}</div>
              <div class="t-sm sign-term"><span>{{ formatServerTime(pendingSign.termStart, false) }}</span><template v-if="pendingSign.termEnd"> → <span>{{ formatServerTime(pendingSign.termEnd, false) }}</span></template><template v-else> 起 · 无固定期限</template></div>
            </div>
          </div>
          <div class="sign-btn">立即签署<IconChevronRight :size="18" /></div>
        </button>
      </template>

      <!-- 待面试：面试通知 / 等驻场联系的倒计时 -->
      <section v-if="status === 'PENDING_INTERVIEW'" class="acard" data-testid="home-interview">
        <div class="acard-hd">
          <h4>{{ app?.notice ? '面试通知' : '等驻场老师联系你' }}</h4>
          <router-link :to="app ? `/reports/${app.applicationId}` : '/reports'" class="link">详情<IconChevronRight :size="16" /></router-link>
        </div>
        <van-loading v-if="appLoading && !app" size="20" />
        <template v-else>
          <div class="jt">{{ app?.jobTitle || '已报名岗位' }}</div>
          <div class="t-sm">{{ [app?.projectName, app?.companyName].filter(Boolean).join(' · ') }}</div>
          <template v-if="app?.notice">
            <DeadlineBar v-if="cd.active.value" class="mt12" :deadline="profile.responseDeadline" v-bind="deadlineCopy('PENDING_INTERVIEW', true)" />
            <div class="divider"></div>
            <InterviewNoticeCard :notice="app.notice" />
          </template>
          <template v-else>
            <DeadlineBar v-if="cd.active.value" class="mt12" :deadline="profile.responseDeadline" v-bind="deadlineCopy('PENDING_INTERVIEW')" />
            <p v-if="cd.active.value" class="t-sm wait-d">到时间还没人联系你，这次报名会自动取消，你可以重新找工作</p>
          </template>
        </template>
      </section>

      <!-- 私域待匹配：24 小时专属跟进倒计时 -->
      <DeadlineBar v-if="status === 'PRIVATE_PENDING' && cd.active.value" :deadline="profile.responseDeadline" v-bind="deadlineCopy('PRIVATE_PENDING')" />

      <!-- 专属顾问推荐了岗位，等他确认 -->
      <button v-if="showRecs" type="button" class="tipbar recb" @click="router.push('/recommendations')">
        <div class="avatar">{{ (company || '顾').slice(0, 1) }}</div>
        <div class="flex1">
          <div class="tipbar-t">专属顾问为你推荐了 {{ journey.pendingRecs.length }} 个岗位</div>
          <div class="tipbar-d">{{ journey.pendingRecs[0]?.jobTitle || '人工挑选' }}<template v-if="journey.pendingRecs.length > 1"> 等</template> · 确认后即可报名</div>
        </div>
        <IconChevronRight :size="20" class="chev" />
      </button>
    </div>

    <div v-else-if="loading" class="state"><van-loading size="28" vertical>加载中…</van-loading></div>
    <div v-else class="state state-block">
      <IconTriangleExclamationPoint :size="48" :stroke-width="1.5" />
      <div class="state-block-t">加载失败</div>
      <div class="state-block-d">{{ loadError || '请检查网络后重试' }}</div>
      <van-button type="primary" @click="reload">重新加载</van-button>
    </div>
  </van-pull-refresh>
</template>

<style scoped>
.member { min-height: var(--page-h-tabbar); }
.top { padding-top: calc(var(--space-4) + env(safe-area-inset-top)); }
.sign-term { margin-top: var(--space-2); }
.sign-term span { white-space: nowrap; }
.jt { font-size: var(--font-size-section); font-weight: var(--font-weight-semibold); color: var(--text-1); }
.mt12 { margin-top: var(--space-3); }
.wait-d { margin-top: var(--space-1); }
.state { padding-top: calc(80px + env(safe-area-inset-top)); }
button.acard { display: block; width: 100%; border: 0; text-align: left; font: inherit; }
.sign-hd { display: flex; gap: var(--space-3); align-items: flex-start; }
.sign-hd > svg { flex: none; margin-top: 2px; color: var(--primary); }
.sign-t { display: flex; align-items: center; gap: var(--space-2); margin-bottom: 2px; font-size: var(--font-size-section); font-weight: var(--font-weight-semibold); line-height: 24px; color: var(--text-1); }
/* 整张卡是一个按钮，里面这块只是画成主按钮的样子 */
.sign-btn { display: flex; align-items: center; justify-content: center; gap: 2px; margin-top: var(--space-4); height: var(--control-height); border-radius: var(--radius-control); background: var(--primary); color: var(--text-on-primary); font-size: var(--font-size-section); font-weight: var(--font-weight-semibold); }
.signc:active .sign-btn { background: var(--primary-hover); }
.recb { width: 100%; align-items: center; border: 0; text-align: left; }
.recb .avatar { background: var(--bg-card); }
.recb .chev { margin-top: 0; }
</style>
