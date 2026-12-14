<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { showSuccessToast, showToast } from 'vant'
import { errorMessage, seekerApi, useDict, type BrokerProgress, type MatchDismissReason, type MatchOutcome } from '@shitu/api-client'
import { domainHint } from '@/utils/domain'
import { IconChevronRight, IconCircleExclamationPoint, IconInbox, IconLock, IconTriangleExclamationPoint } from '@shitu/ui-icons'
import { formatRelative, formatServerTime, untilText } from '@/utils/time'
import AppBar from '@/components/AppBar.vue'
import JobCard from '@/components/JobCard.vue'
import { useJourney } from '@/composables/useJourney'
import { useMatchSession } from '@/composables/useMatchSession'
import { useQuizEdit } from '@/composables/useQuizEdit'
import { answerTexts, isVisible } from '@/utils/quiz'

/**
 * S-16 匹配结果（C-304 / C-306，D-65）：最多 3 个达到展示线的岗位（可能少于 3 个）；每个岗位显示三档匹配度（不显示数字）、
 * 为什么推荐、风险提示；本次匹配用到的默认做法在列表上方统一说明。报名前可无限次重新匹配 / 修改答案。
 * S-17 没有达到展示线的岗位（C-305 / D-38）：专属服务 → 已转本公司人才经纪人；自由求职 → 给出放宽工资 / 放宽通勤 / 重新答题三个出路，
 * 不拿不合适的岗位凑数。
 */
const router = useRouter()
const { label } = useDict()
const { match, profile, locked, appliedLock, lockText } = useMatchSession()
const { editAnswers } = useQuizEdit()

const loading = ref(!match.outcome)
const loadError = ref('')
const outcome = computed<MatchOutcome | null>(() => match.outcome)

async function load(force = false) {
  loading.value = !match.outcome
  loadError.value = ''
  try {
    await match.loadLatest(force)
  } catch (e) {
    loadError.value = errorMessage(e, '加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}
// 从岗位详情等返回时也能恢复最近一次结果（后端快照）
void load(!match.outcome)

const isPrivateScope = computed(() => outcome.value?.scope === 'OWN_COMPANY' || outcome.value?.scope === 'INTERNAL_TRANSFER_ONLY')
const company = computed(() => profile.value?.boundCompanyName ?? '')
const scopeText = computed(() => {
  const o = outcome.value
  if (!o) return ''
  if (o.scope === 'OWN_COMPANY') return `${company.value || '本公司'}的岗位`
  if (o.scope === 'ALL_PLATFORM') return '全平台的岗位'
  if (o.scope === 'INTERNAL_TRANSFER_ONLY') return '本公司内部能调的岗位'
  return label('MatchScope', o.scope)
})
// 后端只返回排序前 3 且达到展示线的岗位；这里再截一次，保证最多 3 张卡
const results = computed(() => (outcome.value?.results ?? []).slice(0, 3))
/** 本次匹配用到的默认做法（如「先按一周内可到岗推荐；重新答题可以修改到岗时间。」），列表上方统一说一次 */
const notes = computed(() => outcome.value?.defaultNotes ?? [])
/** 已有进行中的报名 / 已在岗：结果只读（与岗位详情页禁用「报名面试」保持一致） */
const employed = computed(() => profile.value?.status === 'EMPLOYED')
const viewOnly = computed(() => locked.value || employed.value)

// S-17 私域匹配度不足：已转专属顾问（内部叫人才经纪人，求职者端统一叫「专属顾问」），推荐结果在「专属顾问推荐」查看（T-203）
const journey = useJourney()
watch(
  () => (outcome.value && !outcome.value.matched && isPrivateScope.value ? outcome.value : null),
  (o) => {
    if (!o) return
    void journey.loadRecs().catch(() => undefined)
    void seekerApi.brokerCase().then((c) => (brokerCase.value = c)).catch(() => undefined)
  },
  { immediate: true },
)

/** C-305：经纪人工单的真实进度；取不到工单时退回到固定的时限说明 */
const brokerCase = ref<BrokerProgress | null>(null)
interface Step { text: string; meta: string; state: '' | 'done' | 'now' }
const brokerSteps = computed<Step[]>(() => {
  const c = brokerCase.value
  if (!c) {
    return [
      { text: '你的找活要求已交给专属顾问', meta: '刚刚', state: 'done' },
      { text: '专属顾问打电话问你想要什么活', meta: '2 小时内', state: 'now' },
      { text: '专属顾问帮你挑岗位', meta: '24 小时内', state: '' },
      { text: '还不满意 → 可以改找全平台的岗位', meta: '保底', state: '' },
    ]
  }
  const open = c.status === 'OPEN' || c.status === 'CONTACTED' || c.status === 'RECOMMENDED'
  const recommended = c.recommendCount > 0
  const left = (due: string, done: string) => (untilText(due) ? `还剩 ${untilText(due)}` : done)
  return [
    { text: '你的找活要求已交给专属顾问', meta: formatRelative(c.createdAt), state: 'done' },
    c.contactedAt
      ? { text: '专属顾问已联系你', meta: formatServerTime(c.contactedAt), state: 'done' }
      : { text: '专属顾问打电话问你想要什么活', meta: open ? left(c.contactDueAt, '已超过 2 小时，平台已催办') : '—', state: open ? 'now' : '' },
    recommended
      ? { text: `已为你推荐 ${c.recommendCount} 个岗位`, meta: formatServerTime(c.firstRecommendedAt), state: 'done' }
      : { text: '专属顾问帮你挑岗位', meta: open ? left(c.resolveDueAt, '即将给出结果') : '—', state: open && c.contactedAt ? 'now' : '' },
    c.status === 'RELEASED'
      ? { text: '已帮你放开，可以找全平台的岗位了', meta: formatServerTime(c.closedAt), state: 'done' }
      : c.status === 'APPLIED'
        ? { text: '你已报名推荐的岗位', meta: formatServerTime(c.closedAt), state: 'done' }
        : { text: '还不满意 → 可以改找全平台的岗位', meta: '保底', state: '' },
  ]
})
const BROKER_TAG: Record<BrokerProgress['status'], { text: string; cls: string }> = {
  OPEN: { text: '待联系', cls: 'status-tag--info' },
  CONTACTED: { text: '已联系', cls: 'status-tag--info' },
  RECOMMENDED: { text: '已推荐岗位', cls: 'status-tag--success' },
  APPLIED: { text: '已报名', cls: 'status-tag--success' },
  RELEASED: { text: '已开放全平台', cls: 'status-tag--warning' },
  CLOSED: { text: '已结束', cls: 'status-tag--neutral' },
}
const brokerTag = computed(() => (brokerCase.value ? BROKER_TAG[brokerCase.value.status] : { text: '处理中', cls: 'status-tag--info' }))

/** S-15 画像摘要：来自本次作答（刷新后从 sessionStorage 恢复；仅后端快照时不展示） */
const portrait = computed(() => {
  const qz = match.quiz
  if (!qz) return []
  return qz.questions.filter((q) => isVisible(q, qz.questions, match.answers)).flatMap((q) => answerTexts(q, match.answers[q.seq]))
})
if (!match.quiz) void match.loadQuiz().catch(() => undefined)

/**
 * 「这个不合适」（D-72）：选一个原因，这个岗位马上从结果里拿掉，近期重新匹配也不再推。
 * 选了工资 / 距离 / 工种 / 班次的，顺手给一个「改这一条再找」的入口——改不改由本人决定，不替他改答案。
 */
type Fix = { field: string; text: string; btn: string }
const REASONS: { code: MatchDismissReason | 'CONDITIONS'; name: string; fix?: Fix }[] = [
  { code: 'SALARY_LOW', name: '工资低了', fix: { field: 'salary_floor', text: '觉得工资低？把最低工资要求改高一点，再找一次。', btn: '改工资要求' } },
  { code: 'TOO_FAR', name: '离得太远', fix: { field: 'commute', text: '觉得太远？把上班路程改短一点，再找一次。', btn: '改通勤要求' } },
  { code: 'JOB_TYPE', name: '不想干这个活', fix: { field: 'job_reject', text: '不想干这类活？在「不想做的工作」里勾上它，再找一次。', btn: '改不想做的工作' } },
  // 点了再问是哪一条（整改意见：条件不合适 → 班次 / 体力 / 住宿 / 到岗时间）
  { code: 'CONDITIONS', name: '工作条件不合适' },
  { code: 'OTHER', name: '其他原因' },
]
const CONDITIONS: { code: MatchDismissReason; name: string; fix: Fix }[] = [
  { code: 'SHIFT', name: '班次 / 加班不合适', fix: { field: 'work_conditions', text: '班次或加班不合适？把能接受的工作条件改一下，再找一次。', btn: '改工作条件' } },
  { code: 'PHYSICAL', name: '太累，体力吃不消', fix: { field: 'work_conditions', text: '觉得太累？把「重体力」改成不接受，再找一次。', btn: '改工作条件' } },
  { code: 'DORM', name: '住的不合适', fix: { field: 'living_plan', text: '住的不合适？把上班后打算住哪儿改一下，再找一次。', btn: '改住宿安排' } },
  { code: 'ARRIVAL', name: '到岗时间赶不上', fix: { field: 'available_time', text: '到岗时间赶不上？把最快什么时候能到岗改一下，再找一次。', btn: '改到岗时间' } },
]
const condShow = ref(false)
const sheetShow = ref(false)
const sheetJob = ref<{ jobId: string; title: string } | null>(null)
const dismissing = ref(false)
/** 最近一次选的原因对应的「改这一条」入口 */
const fix = ref<Fix | null>(null)
const dismissed = computed(() => outcome.value?.dismissed ?? 0)
const sheetActions = REASONS.map((r) => ({ name: r.name, code: r.code }))
const condActions = CONDITIONS.map((r) => ({ name: r.name, code: r.code }))
function askDismiss(j: { jobId: string; title: string }) {
  sheetJob.value = j
  sheetShow.value = true
}
async function onReason(item: { code: MatchDismissReason | 'CONDITIONS' }) {
  const j = sheetJob.value
  sheetShow.value = false
  condShow.value = false
  if (item.code === 'CONDITIONS') {
    condShow.value = true
    return
  }
  const code = item.code
  if (!j || dismissing.value) return
  dismissing.value = true
  try {
    match.setOutcome(await seekerApi.dismissJob(j.jobId, code))
    fix.value = [...REASONS, ...CONDITIONS].find((r) => r.code === code)?.fix ?? null
    showSuccessToast('记下了，不再推这个')
  } catch (e) {
    showToast(errorMessage(e, '没有记上，请稍后再试'))
  } finally {
    dismissing.value = false
  }
}

function openJob(jobId: string) {
  void router.push(`/jobs/${jobId}`)
}
/** 重新匹配 / 修改答案：回到答题页，已答的内容都留着；field 指定直接落到哪道题（工资底线 / 通勤） */
function rematch(field?: string) {
  void editAnswers(field)
}
</script>

<template>
  <div class="result">
    <AppBar title="匹配结果" fallback="/" :on-back="() => router.replace('/')">
      <template #right>
        <button v-if="!viewOnly && outcome" type="button" class="bar-act" @click="rematch()">重新匹配</button>
      </template>
    </AppBar>

    <div v-if="loading" class="page-state"><van-loading size="28" vertical>加载中…</van-loading></div>
    <div v-else-if="loadError" class="state-block">
      <IconTriangleExclamationPoint :size="48" :stroke-width="1.5" />
      <div class="state-block-t">加载失败</div>
      <div class="state-block-d">{{ loadError }}</div>
      <van-button type="primary" @click="load(true)">重新加载</van-button>
    </div>
    <div v-else-if="!outcome" class="state-block">
      <IconInbox :size="48" :stroke-width="1.5" />
      <div class="state-block-t">还没有匹配结果</div>
      <div class="state-block-d">{{ viewOnly ? `${lockText}。` : '先完成 AI 问薪吧' }}</div>
      <van-button v-if="!viewOnly" type="primary" @click="router.replace('/match')">开始 AI 问薪</van-button>
    </div>

    <!-- S-16：有达到展示线的岗位 -->
    <div v-else-if="outcome.matched && results.length" class="pad stack">
      <header class="hd">
        <div class="flex1">
          <h1>{{ viewOnly ? `上次匹配到 ${results.length} 个岗位` : `为你锁定 ${results.length} 个岗位` }}</h1>
          <p>找的是{{ scopeText }} · {{ viewOnly ? '现在只能看' : '从中选 1 个报名' }}</p>
          <p class="tag-hint">{{ domainHint(isPrivateScope ? 'PRIVATE' : 'PUBLIC') }}</p>
        </div>
        <span class="status-tag status-tag--info">{{ label('DomainTag', isPrivateScope ? 'PRIVATE' : 'PUBLIC') }}</span>
      </header>

      <section v-if="viewOnly" class="tipbar tipbar--warn">
        <IconLock :size="20" />
        <div class="flex1">
          <div class="tipbar-t">{{ lockText }}。</div>
          <div class="tipbar-d">{{ employed ? '以下为上次的匹配结果，仅可查看岗位信息，不能报名。' : '以下岗位仅可查看、不能报名，报名进度请到「我的报名」查看。' }}</div>
        </div>
      </section>

      <section v-if="portrait.length" class="acard">
        <div class="acard-hd">
          <h4>你的找活要求</h4>
          <button v-if="!viewOnly" type="button" class="link" data-testid="edit-answers" @click="rematch()">修改答案<IconChevronRight :size="16" /></button>
          <span v-else class="t-xs">只用来帮你找活</span>
        </div>
        <ul class="chips portrait">
          <li v-for="p in portrait" :key="p" class="chip">{{ p }}</li>
        </ul>
      </section>

      <section v-if="notes.length" class="dnotes" data-testid="default-notes">
        <IconCircleExclamationPoint :size="18" />
        <div class="flex1">
          <p v-for="n in notes" :key="n">{{ n }}</p>
        </div>
      </section>

      <section v-if="fix && !viewOnly" class="tipbar" data-testid="fix-tip">
        <IconCircleExclamationPoint :size="20" />
        <div class="flex1">
          <div class="tipbar-d">{{ fix.text }}</div>
          <button type="button" class="link fix-go" @click="rematch(fix.field)">{{ fix.btn }}<IconChevronRight :size="16" /></button>
        </div>
      </section>

      <div v-for="(j, i) in results" :key="j.jobId" class="jc">
        <JobCard :job="j" :top="i === 0" :view-only="viewOnly" :hide-notes="notes" @open="openJob" />
        <button v-if="!viewOnly" type="button" class="nope" :data-testid="`dismiss-${i}`" :disabled="dismissing" @click="askDismiss(j)">这个不合适</button>
      </div>

      <div class="note">
        <b>{{ results.length < 3 ? '只给你看条件对得上的岗位。' : '只给你看 3 个，是故意的。' }}</b>这里没有岗位列表，答完 AI 问薪的题才会推荐，只推荐条件对得上的岗位。<template v-if="!viewOnly">都不满意可以重新匹配，次数不限。</template>
      </div>
      <van-button v-if="!viewOnly" block @click="rematch()">都不满意，重新匹配</van-button>
      <van-button v-else-if="appliedLock" block @click="router.push('/reports')">查看我的报名</van-button>
      <van-button v-else-if="employed" block @click="router.push('/work')">查看我的工作</van-button>
      <div class="page-bottom-gap"></div>
    </div>

    <!-- D-72：推荐的岗位都被本人点了「不合适」 -->
    <div v-else-if="outcome.matched && dismissed > 0" class="pad stack" data-testid="all-dismissed">
      <section class="acard">
        <div class="state-block none">
          <IconInbox :size="48" :stroke-width="1.5" />
          <div class="state-block-t">这 {{ dismissed }} 个你都说不合适</div>
          <div class="state-block-d">已经记下，不再给你推这几个岗位。</div>
          <div class="state-block-d">{{ viewOnly ? `${lockText}。` : '改一下要求再找一次，已经答过的不用重填。' }}</div>
        </div>
      </section>
      <div v-if="!viewOnly" class="relax">
        <van-button v-if="fix" type="primary" size="large" block data-testid="fix-go" @click="rematch(fix.field)">{{ fix.btn }}，再找一次</van-button>
        <van-button :type="fix ? 'default' : 'primary'" size="large" block @click="rematch()">重新答题</van-button>
      </div>
      <div class="page-bottom-gap"></div>
    </div>

    <!-- S-17：没有达到展示线的岗位（不展示凑数的推荐） -->
    <template v-else>
      <div class="pad stack">
        <section class="acard">
          <div class="state-block none">
            <IconCircleExclamationPoint :size="48" :stroke-width="1.5" />
            <div class="state-block-t">{{ isPrivateScope ? '暂时没有条件对得上的岗位' : '暂时没有特别合适的岗位' }}</div>
            <template v-if="isPrivateScope">
              <div class="state-block-d">{{ company || '本公司' }}现在没有跟你条件对得上的岗位。</div>
              <div class="state-block-d">为避免推荐「货不对板」的岗位，我们不展示低匹配结果。</div>
            </template>
            <template v-else>
              <div class="state-block-d">{{ viewOnly ? `${lockText}。` : '可以把条件放宽一点再找一次，已经答过的不用重填。' }}</div>
            </template>
          </div>
        </section>

        <section v-if="notes.length" class="dnotes" data-testid="default-notes">
          <IconCircleExclamationPoint :size="18" />
          <div class="flex1">
            <p v-for="n in notes" :key="n">{{ n }}</p>
          </div>
        </section>

        <template v-if="isPrivateScope">
          <section class="acard">
            <div class="acard-hd"><h4>已为你安排专属顾问</h4><span class="status-tag" :class="brokerTag.cls">{{ brokerTag.text }}</span></div>
            <div class="b-t">{{ brokerCase?.companyName || company || '本公司' }} · 专属顾问</div>
            <p class="b-d">将在 2 小时内与你电话沟通，24 小时内给出推荐结果</p>
            <div class="divider"></div>
            <ul class="tl">
              <li v-for="(st, i) in brokerSteps" :key="i" :class="st.state">
                <div class="tl-t">{{ st.text }}<span v-if="st.state" class="status-tag" :class="st.state === 'done' ? 'status-tag--success' : 'status-tag--info'">{{ st.state === 'done' ? '已完成' : '进行中' }}</span></div>
                <div class="tl-m">{{ st.meta }}</div>
              </li>
            </ul>
          </section>
          <router-link to="/recommendations" class="acard recl">
            <div class="flex1">
              <div class="b-t">{{ journey.pendingRecs.length ? `顾问已为你推荐 ${journey.pendingRecs.length} 个岗位` : viewOnly ? '暂无顾问推荐' : '专属顾问正在为你挑选岗位' }}</div>
              <p class="b-d">{{ journey.pendingRecs.length ? (viewOnly ? '当前仅可查看' : '确认后即可按正常流程报名') : viewOnly ? lockText : '有推荐时会通过站内消息通知你' }}</p>
            </div>
            <span class="link">{{ journey.pendingRecs.length ? '去看看' : '查看' }}<IconChevronRight :size="16" /></span>
          </router-link>
          <div class="note">
            <b>请保持手机畅通。</b>如推荐的岗位你仍不满意，顾问会为你开放全平台岗位匹配，可以在所有劳务公司的岗位中选择。
          </div>
        </template>
        <van-button v-else-if="appliedLock" block @click="router.push('/reports')">查看我的报名</van-button>
        <van-button v-else-if="employed" block @click="router.push('/work')">查看我的工作</van-button>

        <!-- 原文用例十七的出路；产品没有岗位列表页，所以没有「看全部岗位」这一项 -->
        <div v-if="!viewOnly" class="relax">
          <van-button :type="isPrivateScope ? 'default' : 'primary'" size="large" block data-testid="relax-salary" @click="rematch('salary_floor')">放宽工资要求</van-button>
          <van-button size="large" block data-testid="relax-commute" @click="rematch('commute')">放宽通勤</van-button>
          <van-button size="large" block data-testid="redo-quiz" @click="rematch()">重新答题</van-button>
        </div>
        <div v-if="isPrivateScope" class="bottom-bar-gap"></div>
        <div v-else class="page-bottom-gap"></div>
      </div>

      <div v-if="isPrivateScope" class="bottom-bar">
        <van-button type="primary" size="large" block @click="router.replace('/')">返回首页等待联系</van-button>
      </div>
    </template>
    <van-action-sheet v-model:show="sheetShow" :title="sheetJob ? `「${sheetJob.title}」哪里不合适？` : ''" :actions="sheetActions" cancel-text="点错了，不选" close-on-click-action teleport="body" @select="onReason" />
    <van-action-sheet v-model:show="condShow" title="是哪一条不合适？" :actions="condActions" cancel-text="点错了，不选" close-on-click-action teleport="body" @select="onReason" />
  </div>
</template>

<style scoped>
.result { min-height: 100vh; }
.hd { display: flex; align-items: flex-start; gap: var(--space-3); }
.hd h1 { font-size: var(--font-size-title); font-weight: var(--font-weight-semibold); line-height: 26px; color: var(--text-1); }
.hd .status-tag { flex: none; margin-top: 2px; }
.tl-t .status-tag { margin-left: var(--space-2); vertical-align: 1px; }
.hd p { margin-top: 2px; font-size: var(--font-size-aux); line-height: 20px; color: var(--text-3); }
.portrait { margin-top: 0; }
.jc { display: flex; flex-direction: column; }
.nope { align-self: flex-end; min-height: 44px; padding: 0 var(--space-2); border: 0; background: none; font: inherit; font-size: var(--font-size-aux); color: var(--text-3); text-decoration: underline; text-underline-offset: 3px; }
.nope:disabled { opacity: 0.5; }
.fix-go { margin-top: var(--space-1); min-height: 44px; padding: 0; border: 0; background: none; font: inherit; font-weight: var(--font-weight-medium); color: var(--primary-text); display: inline-flex; align-items: center; }
.none { padding: var(--space-4) 0; }
.none > svg { color: var(--warning-text); }
.b-t { font-size: var(--font-size-body); font-weight: var(--font-weight-medium); line-height: 22px; color: var(--text-1); }
.b-d { margin-top: 2px; font-size: var(--font-size-aux); line-height: 20px; color: var(--text-3); }
.recl { display: flex; align-items: center; gap: var(--space-3); min-height: 44px; text-decoration: none; color: inherit; }
</style>
