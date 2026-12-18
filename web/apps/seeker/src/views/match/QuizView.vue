<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { showConfirmDialog, showDialog, showToast, type CascaderOption } from 'vant'
import { errorMessage, isApiError, seekerApi, type MatrixChoice, type QuizOption, type QuizQuestion, type QuizView } from '@shitu/api-client'
import { IconCalendar, IconCheck, IconChevronRight, IconInbox, IconLock, IconMapPin, IconTriangleExclamationPoint } from '@shitu/ui-icons'
import AppBar from '@/components/AppBar.vue'
import { useMatchSession } from '@/composables/useMatchSession'
import { useChannelStore } from '@/stores/channel'
import { CITY_COLUMNS, provinceOf } from '@/utils/cities'
import {
  MATRIX_COLUMNS,
  NOTE_MAX,
  ageFromBirth,
  birthYears,
  firstMissing,
  firstMissingGroup,
  groupIndexOf,
  followUpOptions,
  groupQuestions,
  isAnswered,
  isVisible,
  missingHint,
  numberRange,
  type AnswerMap,
  type PickedArea,
} from '@/utils/quiz'

/**
 * S-12 / S-13 答题（C-302，题库 v4，D-79）：7 道大题，一屏一道；一道大题里的几行小题在同一屏依次出现
 * （前一行答完下一行才出来），追问小题按 config.showIf 决定出不出现。可返回修改。S-14 生成画像。
 * 每道选择题最多 4 个选项，全部直接摆出来，没有「更多选项」。
 * 题型：单选、多选（工种大类，有互斥选项）、区域（省 / 市 / 区县点选，不填镇街）、数字（年龄：选出生年月，自动换算）、
 * 矩阵（四项工作条件 接受 / 不接受 / 看情况，「看情况」在该行下面出追问小按钮）。
 * 每一屏点「下一步」时本地检查并用大白话提示缺什么。游客也能答：答完看打码预览，登录后再看完整岗位。
 */
const router = useRouter()
const route = useRoute()
const { auth, match, profile, locked, appliedLock, lockText, isGuest } = useMatchSession()
/** 从结果页「放宽要求」进来（D-78）：只改这一道题，改完直接重新匹配，不用把后面的题再点一遍 */
const relax = computed(() => route.query.relax === '1')
const channel = useChannelStore()

const quiz = ref<QuizView | null>(null)
const loading = ref(true)
const loadError = ref('')

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    // 介绍页取消后（D-78）由这里刷新档案（锁定态要是最新的）和邀请公司
    const [, q] = await Promise.all([(isGuest.value ? channel.loadInfo() : auth.loadProfile()).catch(() => undefined), match.loadQuiz()])
    quiz.value = q
    if (!quiz.value.questions.length) loadError.value = '题库暂未配置，请稍后再试'
  } catch (e) {
    loadError.value = errorMessage(e, '题目加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}
void load()

const questions = computed<QuizQuestion[]>(() => quiz.value?.questions ?? [])
const groups = computed(() => groupQuestions(questions.value))
const total = computed(() => groups.value.length)
const step = computed(() => Math.min(match.step, Math.max(0, total.value - 1)))
const group = computed(() => groups.value[step.value])
const answers = computed<AnswerMap>(() => match.answers)
const isLast = computed(() => step.value >= total.value - 1)
const visible = (q: QuizQuestion) => isVisible(q, questions.value, answers.value)

/** 这一屏要显示的小题：依次出现，前一行答完下一行才出来；不该出现的追问不显示 */
const shown = computed<QuizQuestion[]>(() => {
  const out: QuizQuestion[] = []
  for (const q of group.value?.questions ?? []) {
    if (!visible(q)) continue
    out.push(q)
    if (!isAnswered(q, answers.value[q.seq])) break
  }
  return out
})

// 进到哪道大题就上报一次（平台用来看哪道题流失最多，seq 传大题号）；游客不上报（没有用户 ID，D-62）；上报失败不影响答题
watch(() => group.value?.no, (no) => { if (no && !isGuest.value) seekerApi.quizStep(no).catch(() => {}) }, { immediate: true })

/** 题干下面的小字：题库配了提示就用题库的 */
function subHint(q: QuizQuestion): string {
  if (q.hint) return q.hint
  if (q.questionType === 'MULTI') {
    const max = q.config?.maxPick
    return max ? `可以多选，已选 ${answers.value[q.seq]?.codes?.length ?? 0} / ${max} 个` : '可以多选'
  }
  if (q.profileField === 'salary_floor') return '只用来帮你筛岗位，不会给招聘的公司看'
  return ''
}

// ---------- 单选 ----------
function choose(q: QuizQuestion, opt: QuizOption) {
  if (opt.needRegion) {
    openCity(q, opt)
    return
  }
  match.setAnswer(q.seq, opt.code)
  void revealNext(q)
}

/** 单选点完后，同一屏新出来的下一行如果在屏幕下方看不到，轻轻滚过去 */
async function revealNext(q: QuizQuestion) {
  await nextTick()
  const next = shown.value[shown.value.findIndex((x) => x.seq === q.seq) + 1]
  if (!next || isAnswered(next, answers.value[next.seq])) return
  const el = document.getElementById(`qb-${next.seq}`)
  if (el && el.getBoundingClientRect().top > window.innerHeight * 0.55) el.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

// ---------- 多选（工种）：有上限；互斥选项（都没做过 / 没有）和别的不能同时选 ----------
function toggle(q: QuizQuestion, opt: QuizOption) {
  const cur = answers.value[q.seq]?.codes ?? []
  const exclusive = q.config?.exclusive ?? []
  let next: string[]
  if (cur.includes(opt.code)) {
    next = cur.filter((c) => c !== opt.code)
  } else if (exclusive.includes(opt.code)) {
    next = [opt.code]
  } else {
    const rest = cur.filter((c) => !exclusive.includes(c))
    const max = q.config?.maxPick
    if (max && rest.length >= max) {
      showToast(`最多选 ${max} 个，想换就先点掉一个`)
      return
    }
    next = [...rest, opt.code]
  }
  match.putAnswer(q.seq, next.length ? { codes: next } : null)
}

// ---------- 区域题：省 / 市 / 区县点选（数据用到时才加载）；不让填镇 / 街道（D-79） ----------
const areaShow = ref(false)
const areaLoading = ref(false)
const areaOptions = shallowRef<CascaderOption[]>([])
const areaValue = ref<string>('')
const areaQ = ref<QuizQuestion | null>(null)
const areaOf = (q: QuizQuestion): PickedArea | undefined => answers.value[q.seq]?.area
const areaText = (q: QuizQuestion) => {
  const a = areaOf(q)
  return a ? [a.province, a.city === a.province ? '' : a.city, a.district].filter(Boolean).join(' ') : ''
}
async function openArea(q: QuizQuestion) {
  if (areaLoading.value) return
  areaQ.value = q
  if (!areaOptions.value.length) {
    areaLoading.value = true
    try {
      areaOptions.value = (await import('@vant/area-data')).useCascaderAreaData()
    } catch {
      showToast('地区列表没加载出来，再点一次试试')
      return
    } finally {
      areaLoading.value = false
    }
  }
  areaValue.value = areaOf(q)?.code ?? ''
  areaShow.value = true
}
function onAreaFinish({ selectedOptions }: { selectedOptions: CascaderOption[] }) {
  areaShow.value = false
  const q = areaQ.value
  const [p, c, d] = selectedOptions
  if (!q || !p?.text || !c?.text) return
  const last = selectedOptions[selectedOptions.length - 1]
  const code = String(last?.value ?? '')
  // 提交的是名称（后端比较时会忽略结尾的 省 / 市 / 区 / 县）
  match.putAnswer(q.seq, { area: { province: p.text, city: c.text, district: (d ?? c).text ?? c.text, code } })
  void revealNext(q)
}

// ---------- 数字题（年龄） ----------
const numText = reactive<Record<number, string>>({})
watch(
  () => group.value?.no,
  () => {
    for (const q of group.value?.questions ?? []) {
      if (q.questionType === 'NUMBER') numText[q.seq] = answers.value[q.seq]?.number != null ? String(answers.value[q.seq]!.number) : ''
    }
  },
  { immediate: true },
)
function numError(q: QuizQuestion): string {
  const t = numText[q.seq]
  if (!t) return ''
  const n = Number(t)
  const { min, max, unit } = numberRange(q)
  return Number.isInteger(n) && n >= min && n <= max ? '' : `请填 ${min}–${max} ${unit}之间的数`
}
function onNumInput(q: QuizQuestion, v: string) {
  const t = v.replace(/\D/g, '').slice(0, 3)
  numText[q.seq] = t
  const n = Number(t)
  const { min, max } = numberRange(q)
  match.putAnswer(q.seq, t && Number.isInteger(n) && n >= min && n <= max ? { number: n } : null)
}

// ---------- 生日（年龄题 config.input = BIRTH_YM）：选出生的年和月，自动换算成年龄；提交的只有年龄 ----------
const isBirth = (q: QuizQuestion) => q.questionType === 'NUMBER' && q.config?.input === 'BIRTH_YM'
const birthShow = ref(false)
const birthQ = ref<QuizQuestion | null>(null)
const birthValue = ref<string[]>([])
const birthColumns = computed(() => {
  const q = birthQ.value
  const { min, max } = q ? numberRange(q) : { min: 18, max: 60 }
  return [
    birthYears(min, max).map((y) => ({ text: `${y} 年`, value: String(y) })),
    Array.from({ length: 12 }, (_, i) => ({ text: `${i + 1} 月`, value: String(i + 1) })),
  ]
})
function openBirth(q: QuizQuestion) {
  birthQ.value = q
  const cur = answers.value[q.seq]?.birth
  // 没选过：先停在 30 岁上下，往上往下滑都不远
  birthValue.value = cur ? cur.split('-').map((x) => String(Number(x))) : [String(new Date().getFullYear() - 30), '1']
  birthShow.value = true
}
function onBirthConfirm({ selectedValues }: { selectedValues: Array<string | number> }) {
  birthShow.value = false
  const q = birthQ.value
  const y = Number(selectedValues[0])
  const m = Number(selectedValues[1])
  if (!q || !y || !m) return
  const age = ageFromBirth(y, m)
  const { min, max } = numberRange(q)
  if (age < min || age > max) {
    match.putAnswer(q.seq, null)
    showToast(age < min ? `要年满 ${min} 岁才能找工作` : `目前只能帮 ${max} 岁以内的朋友找工作`)
    return
  }
  match.putAnswer(q.seq, { number: age, birth: `${y}-${String(m).padStart(2, '0')}` })
}
function birthText(q: QuizQuestion): string {
  const a = answers.value[q.seq]
  if (a?.number == null) return ''
  if (!a.birth) return `${a.number} 岁`
  const [y, m] = a.birth.split('-')
  return `${y} 年 ${Number(m)} 月 · ${a.number} 岁`
}

// ---------- 矩阵题（工作条件 接受 / 不接受 / 看情况；「看情况」出追问小按钮） ----------
function pickCell(q: QuizQuestion, rowCode: string, v: MatrixChoice) {
  const cur = answers.value[q.seq] ?? {}
  const matrix = { ...(cur.matrix ?? {}), [rowCode]: v }
  const notes = { ...(cur.notes ?? {}) }
  if (v !== 'DEPENDS') delete notes[rowCode]
  match.putAnswer(q.seq, { matrix, notes })
}
/** 追问：固定选项存选项编码；旧题库没有固定选项时存用户填的一句话 */
function setNote(q: QuizQuestion, rowCode: string, text: string) {
  const cur = answers.value[q.seq] ?? {}
  const notes = { ...(cur.notes ?? {}) }
  if (text) notes[rowCode] = text.slice(0, NOTE_MAX)
  else delete notes[rowCode]
  match.putAnswer(q.seq, { matrix: cur.matrix, notes })
}
const followUp = (q: QuizQuestion) => q.config?.followUp || '什么情况下可以？'

// ---------- 上一步 / 下一步 ----------
function toTop() {
  window.scrollTo(0, 0)
}
/** 这一屏缺什么就提示什么，并滚到那一行 */
function warnMissing(q: QuizQuestion) {
  showToast((q.questionType === 'NUMBER' && !isBirth(q) && numError(q)) || missingHint(q, answers.value[q.seq]))
  void nextTick(() => document.getElementById(`qb-${q.seq}`)?.scrollIntoView({ block: 'start' }))
}
function next() {
  if (!group.value || analyzing.value) return
  const miss = firstMissing(group.value, questions.value, answers.value)
  if (miss) {
    warnMissing(miss)
    return
  }
  if (isLast.value || relax.value) {
    void submit()
    return
  }
  match.setStep(step.value + 1)
  toTop()
}

function prev() {
  if (analyzing.value) return
  if (step.value > 0) {
    match.setStep(step.value - 1)
    toTop()
  } else {
    void exit()
  }
}

function jump(i: number) {
  match.setStep(i)
  toTop()
}

async function exit() {
  if (analyzing.value) return
  try {
    await showConfirmDialog({ title: '退出问薪', message: '已选的答案会保留，下次可以继续。确定退出吗？', confirmButtonText: '退出', cancelButtonText: '继续答题' })
  } catch {
    return
  }
  void router.replace('/')
}

// ---------- 城市选择（旧题库的地域锁定题；题库 v3 不会走到） ----------
const cityShow = ref(false)
const cityQ = ref<QuizQuestion | null>(null)
const cityOpt = ref<QuizOption | null>(null)
const cityValues = ref<string[]>(['江苏', '苏州'])
function openCity(q: QuizQuestion, opt: QuizOption) {
  cityQ.value = q
  cityOpt.value = opt
  const cur = answers.value[q.seq]?.region
  const prov = cur ? provinceOf(cur) : undefined
  cityValues.value = prov && cur ? [prov, cur] : ['江苏', '苏州']
  cityShow.value = true
}
function onCityConfirm({ selectedValues }: { selectedValues: Array<string | number> }) {
  const city = String(selectedValues[selectedValues.length - 1] ?? '')
  cityShow.value = false
  if (!cityQ.value || !cityOpt.value || !city) return
  match.setAnswer(cityQ.value.seq, cityOpt.value.code, city)
}

// ---------- 提交匹配（S-14 画像生成） ----------
const analyzing = ref(false)
const phase = ref(0)
let phaseTimer: ReturnType<typeof setInterval> | undefined
onBeforeUnmount(() => clearInterval(phaseTimer))

const scopeName = computed(() => {
  // 没登录：有邀请公司就只看这家公司的岗位，否则全平台（与预览接口一致）
  if (isGuest.value) return channel.inviter ? `${channel.inviter}的岗位` : '全平台的岗位'
  const p = profile.value
  if (!p) return ''
  if (p.matchScope === 'OWN_COMPANY') return `${p.boundCompanyName ?? '本公司'}的岗位`
  if (p.matchScope === 'ALL_PLATFORM') return '全平台的岗位'
  if (p.matchScope === 'INTERNAL_TRANSFER_ONLY') return '本公司内部能调的岗位'
  return ''
})
const phases = computed(() => [
  `看完你的 ${total.value} 个回答`,
  `只在${scopeName.value || '你能报的岗位'}里找`,
  '去掉招满了、暂停招人的岗位',
  '条件最对得上的排前面',
  '把结果给你',
])

/** 工作条件整题全选了「不接受」（原文异常用例二）：提交前中性地问一次，可以继续 */
const allRejectQ = computed(() =>
  questions.value.find(
    (q) => q.questionType === 'MATRIX' && visible(q) && q.options.length > 1 && q.options.every((r) => answers.value[q.seq]?.matrix?.[r.code] === 'REJECT'),
  ),
)
/** 已经问过并且用户选了继续：同一次答题不再重复问（改过这道题会重新问） */
let rejectConfirmed = false
watch(allRejectQ, (q) => { if (!q) rejectConfirmed = false })

/**
 * 一致性提示（D-74，规则与后端 Consistency 一致）：答案之间对不上时提交前问一次，可以继续；
 * 同一组答案只问一次，改过相关的题会重新问。
 */
function optionIndex(field: string): number {
  const q = questions.value.find((x) => x.profileField === field && visible(x))
  const code = q ? answers.value[q.seq]?.code : undefined
  return q && code ? q.options.findIndex((o) => o.code === code && o.min != null) : -1
}
function codeOf(field: string): string | undefined {
  const q = questions.value.find((x) => x.profileField === field && visible(x))
  return q ? answers.value[q.seq]?.code : undefined
}
const inconsistencies = computed(() => {
  const out: { key: string; field: string; message: string }[] = []
  const last = optionIndex('last_salary')
  const floor = optionIndex('salary_floor')
  if (last >= 0 && floor - last >= 2) {
    out.push({ key: `salary:${last}:${floor}`, field: 'salary_floor', message: '你要的最低工资比上一份高出不少，能找到的岗位可能会少一些。是不是选对了？' })
  }
  // 旧题库（v3）才有「住哪儿」这道题
  if (codeOf('commute') === 'WITHIN_30MIN' && codeOf('living_plan') === 'DORM') {
    out.push({ key: 'commute-dorm', field: 'living_plan', message: '你选了路上 30 分钟以内，又选了住厂里宿舍。住宿舍的话离家远近就不要紧了，我们按住宿舍给你找，可以吗？' })
  }
  return out
})
const confirmedChecks = new Set<string>()

async function submit() {
  const gi = firstMissingGroup(groups.value, questions.value, answers.value)
  if (gi >= 0) {
    const miss = firstMissing(groups.value[gi]!, questions.value, answers.value)
    jump(gi)
    if (miss) warnMissing(miss)
    return
  }
  if (allRejectQ.value && !rejectConfirmed) {
    try {
      await showConfirmDialog({
        title: '确认一下',
        message: '你选了多个不接受，可选的岗位可能很少，要不要调整？',
        confirmButtonText: '不调整，继续',
        cancelButtonText: '回去调整',
      })
      rejectConfirmed = true
    } catch {
      jump(Math.max(0, groups.value.findIndex((g) => g.questions.some((q) => q.seq === allRejectQ.value?.seq))))
      return
    }
  }
  for (const c of inconsistencies.value) {
    if (confirmedChecks.has(c.key)) continue
    try {
      await showConfirmDialog({ title: '确认一下', message: c.message, confirmButtonText: '没选错，继续', cancelButtonText: '回去改一下' })
      confirmedChecks.add(c.key)
    } catch {
      jump(Math.max(0, groupIndexOf(groups.value, c.field)))
      return
    }
  }
  analyzing.value = true
  phase.value = 0
  phaseTimer = setInterval(() => {
    if (phase.value < phases.value.length - 1) phase.value++
  }, 520)
  const minWait = new Promise((r) => setTimeout(r, 2300))
  try {
    // 没登录：只看打码预览，不落库；登录用户：正式匹配
    await Promise.all([minWait, isGuest.value ? match.runPreview(channel.submitCode()) : match.runMatch()])
    clearInterval(phaseTimer)
    phase.value = phases.value.length
    await new Promise((r) => setTimeout(r, 300))
    await router.replace(isGuest.value ? '/match/preview' : '/match/result')
  } catch (e) {
    clearInterval(phaseTimer)
    analyzing.value = false
    if (isApiError(e, 'LC_4003')) {
      try {
        await showConfirmDialog({ title: '暂不能重新找工作', message: e.message, confirmButtonText: '查看我的报名', cancelButtonText: '回首页' })
        void router.replace('/reports')
      } catch {
        void router.replace('/')
      }
      return
    }
    await showDialog({ title: '提交没成功', message: errorMessage(e, '网络不太好，请稍后再试') })
  }
}
const progress = computed(() => Math.min(100, Math.round((phase.value / phases.value.length) * 100)))
</script>

<template>
  <div class="quiz">
    <AppBar title="AI 问薪" :on-back="prev">
      <template #right><button type="button" class="bar-act" @click="exit">退出</button></template>
    </AppBar>

    <div v-if="locked" class="state-block">
      <IconLock :size="48" :stroke-width="1.5" />
      <div class="state-block-t">暂不能重新找工作</div>
      <div class="state-block-d">{{ lockText }}</div>
      <van-button v-if="appliedLock" type="primary" @click="router.replace('/reports')">查看我的报名</van-button>
      <van-button v-else type="primary" @click="router.replace('/')">返回首页</van-button>
    </div>
    <div v-else-if="loading" class="page-state"><van-loading size="28" vertical>题目加载中…</van-loading></div>
    <div v-else-if="loadError" class="state-block">
      <component :is="quiz ? IconInbox : IconTriangleExclamationPoint" :size="48" :stroke-width="1.5" />
      <div class="state-block-t">{{ quiz ? '暂时没有题目' : '加载失败' }}</div>
      <div class="state-block-d">{{ loadError }}</div>
      <van-button type="primary" @click="load">重新加载</van-button>
    </div>

    <template v-else-if="group">
      <div class="pad">
        <div class="bar prog" role="progressbar" aria-label="答题进度" aria-valuemin="0" :aria-valuemax="total" :aria-valuenow="step + 1" data-testid="quiz-progress" :data-step="step + 1">
          <i class="sig" :style="{ width: ((step + 1) / total) * 100 + '%' }"></i>
        </div>
        <p class="lead">{{ relax ? '改好这一条，马上按新要求重新匹配' : '请回答下面几个问题，以便为你做更精准的匹配' }}</p>

        <section v-for="(q, qi) in shown" :id="`qb-${q.seq}`" :key="q.seq" class="qblock" :data-testid="`q-${q.profileField}`">
          <component :is="qi === 0 ? 'h1' : 'h2'" class="stem">{{ q.stem }}</component>
          <p v-if="subHint(q)" class="stem-d">{{ subHint(q) }}</p>

          <!-- 生日：点开选 年 / 月，选好后显示年月和换算出来的年龄 -->
          <div v-if="isBirth(q)" class="opts">
            <button type="button" class="qopt area-btn" :class="{ sel: answers[q.seq]?.number != null }" data-testid="birth-open" @click="openBirth(q)">
              <IconCalendar :size="20" />
              <span class="flex1">
                {{ birthText(q) || '点这里选出生的年和月' }}
                <span v-if="answers[q.seq]?.number != null" class="sub">点一下可以重新选</span>
              </span>
              <IconChevronRight :size="20" />
            </button>
          </div>

          <!-- 数字题（旧题库的年龄）：只有一个大输入框 -->
          <div v-else-if="q.questionType === 'NUMBER'" class="num">
            <div class="num-row">
              <label class="num-box" :class="{ err: !!numError(q) }">
                <input
                  :value="numText[q.seq]"
                  class="num-in"
                  type="tel"
                  inputmode="numeric"
                  maxlength="3"
                  :aria-label="q.stem"
                  :data-testid="`num-${q.profileField}`"
                  placeholder="比如 28"
                  @input="onNumInput(q, ($event.target as HTMLInputElement).value)"
                />
                <span v-if="numberRange(q).unit" class="num-unit">{{ numberRange(q).unit }}</span>
              </label>
            </div>
            <p class="num-tip" :class="{ err: !!numError(q) }">{{ numError(q) || `填 ${numberRange(q).min}–${numberRange(q).max} ${numberRange(q).unit}之间的数` }}</p>
          </div>

          <!-- 矩阵题：每行一个工作条件，三个大按钮；选「看情况」在这一行下面出追问小按钮 -->
          <div v-else-if="q.questionType === 'MATRIX'" class="mtx">
            <div v-for="r in q.options" :key="r.code" class="mrow">
              <div class="mrow-t">{{ r.label }}<span v-if="r.sub" class="sub">{{ r.sub }}</span></div>
              <div class="mcells" role="radiogroup" :aria-label="r.label">
                <button
                  v-for="c in MATRIX_COLUMNS"
                  :key="c.value"
                  type="button"
                  class="mcell"
                  role="radio"
                  :data-testid="`mx-${r.code}-${c.value}`"
                  :aria-checked="answers[q.seq]?.matrix?.[r.code] === c.value"
                  :class="{ sel: answers[q.seq]?.matrix?.[r.code] === c.value }"
                  @click="pickCell(q, r.code, c.value)"
                >{{ c.label }}</button>
              </div>
              <template v-if="answers[q.seq]?.matrix?.[r.code] === 'DEPENDS'">
                <div v-if="followUpOptions(q).length" class="mfollow" role="radiogroup" :aria-label="`${r.label}：${followUp(q)}`">
                  <p class="mfollow-t">{{ followUp(q) }}</p>
                  <div class="mfollow-opts">
                    <button
                      v-for="f in followUpOptions(q)"
                      :key="f.code"
                      type="button"
                      class="mfo"
                      role="radio"
                      :data-testid="`fu-${r.code}-${f.code}`"
                      :aria-checked="answers[q.seq]?.notes?.[r.code] === f.code"
                      :class="{ sel: answers[q.seq]?.notes?.[r.code] === f.code }"
                      @click="setNote(q, r.code, f.code)"
                    >{{ f.label }}</button>
                  </div>
                </div>
                <van-field
                  v-else
                  :model-value="answers[q.seq]?.notes?.[r.code] ?? ''"
                  class="mnote"
                  :placeholder="`${followUp(q)}（可不填）`"
                  :maxlength="NOTE_MAX"
                  :border="false"
                  @update:model-value="(v: string) => setNote(q, r.code, v)"
                />
              </template>
            </div>
          </div>

          <!-- 区域题：点开选 省 / 市 / 区县 -->
          <div v-else-if="q.questionType === 'AREA'" class="opts">
            <button type="button" class="qopt area-btn" :class="{ sel: !!areaOf(q) }" data-testid="area-open" @click="openArea(q)">
              <IconMapPin :size="20" />
              <span class="flex1">
                {{ areaText(q) || '点这里选 省 / 市 / 区县' }}
                <span v-if="areaOf(q)" class="sub">点一下可以重新选</span>
              </span>
              <van-loading v-if="areaLoading" size="18" />
              <IconChevronRight v-else :size="20" />
            </button>
          </div>

          <!-- 多选：单列大按钮 -->
          <div v-else-if="q.questionType === 'MULTI'" class="opts" role="group" :aria-label="q.stem">
            <button
              v-for="o in q.options"
              :key="o.code"
              type="button"
              class="qopt"
              role="checkbox"
              :data-testid="`opt-${q.profileField}-${o.code}`"
              :aria-checked="!!answers[q.seq]?.codes?.includes(o.code)"
              :class="{ sel: answers[q.seq]?.codes?.includes(o.code) }"
              @click="toggle(q, o)"
            >
              <span class="flex1">{{ o.label }}<span v-if="o.sub" class="sub">{{ o.sub }}</span></span>
              <IconCheck v-if="answers[q.seq]?.codes?.includes(o.code)" :size="20" :stroke-width="2.25" />
            </button>
          </div>

          <!-- 单选：单列大按钮 -->
          <div v-else class="opts" role="radiogroup" :aria-label="q.stem">
            <button
              v-for="o in q.options"
              :key="o.code"
              type="button"
              class="qopt"
              role="radio"
              :data-testid="`opt-${q.profileField}-${o.code}`"
              :aria-checked="answers[q.seq]?.code === o.code"
              :class="{ sel: answers[q.seq]?.code === o.code }"
              @click="choose(q, o)"
            >
              <span class="flex1">
                {{ o.label }}
                <span v-if="o.sub" class="sub">{{ o.sub }}</span>
                <span v-if="o.needRegion && answers[q.seq]?.code === o.code && answers[q.seq]?.region" class="sub">已选：{{ answers[q.seq]?.region }} · 点击修改</span>
                <span v-else-if="o.needRegion" class="sub">选择后需选择城市</span>
              </span>
              <IconCheck v-if="answers[q.seq]?.code === o.code" :size="20" :stroke-width="2.25" />
            </button>
          </div>
        </section>

        <div class="bottom-bar-gap"></div>
      </div>

      <div class="bottom-bar row">
        <van-button v-if="relax" size="large" class="prev" @click="router.back()">不改了</van-button>
        <van-button v-else size="large" class="prev" data-testid="quiz-prev" :disabled="step === 0" @click="prev">上一步</van-button>
        <van-button type="primary" size="large" class="next" data-testid="quiz-next" @click="next">
          {{ relax ? '按新要求重新匹配' : isLast ? '看匹配结果' : '下一步' }}
        </van-button>
      </div>
    </template>

    <van-popup v-model:show="areaShow" round position="bottom" teleport="body" :close-on-popstate="true">
      <van-cascader
        v-model="areaValue"
        class="area-pick"
        title="你现在住哪儿"
        placeholder="请选择"
        :options="areaOptions"
        @close="areaShow = false"
        @finish="onAreaFinish"
      >
        <template #option="{ option }"><span :data-area="option.value">{{ option.text }}</span></template>
      </van-cascader>
      <div class="page-bottom-gap"></div>
    </van-popup>

    <van-popup v-model:show="birthShow" round position="bottom" teleport="body" :close-on-popstate="true">
      <van-picker v-model="birthValue" class="birth-pick" title="你的生日" :columns="birthColumns" confirm-button-text="选好了" :option-height="48" @confirm="onBirthConfirm" @cancel="birthShow = false" />
      <div class="page-bottom-gap"></div>
    </van-popup>

    <van-popup v-model:show="cityShow" round position="bottom" teleport="body" :close-on-popstate="true">
      <van-picker v-model="cityValues" title="选择你想去的城市" :columns="CITY_COLUMNS" @confirm="onCityConfirm" @cancel="cityShow = false">
        <template #columns-top>
          <p class="city-tip">昆山、太仓、常熟、张家港等县级市请选「苏州」，只找所选城市的岗位</p>
        </template>
      </van-picker>
      <div class="page-bottom-gap"></div>
    </van-popup>

    <transition name="fade">
      <div v-if="analyzing" class="analyzing" role="status" aria-live="polite">
        <div class="acard">
        <van-loading size="32" class="a-spin" />
        <div class="a-t">正在为你匹配岗位…</div>
        <p class="a-d">正在{{ scopeName || '你能报的岗位' }}里挑条件对得上的</p>
        <ul class="a-steps">
          <li v-for="(t, i) in phases" :key="i" :class="{ done: i < phase, now: i === phase }">
            <span class="mk"><IconCheck v-if="i < phase" :size="16" :stroke-width="2.25" /><i v-else></i></span>{{ t }}
          </li>
        </ul>
        <div class="bar a-bar"><i class="sig" :style="{ width: progress + '%' }"></i></div>
        <div class="row-b a-foot"><span>稍等一下</span><span>{{ progress }}%</span></div>
        </div>
      </div>
    </transition>
  </div>
</template>

<style scoped>
.quiz { min-height: 100vh; }
.prog { height: 6px; background: var(--border); }
.lead { margin-top: var(--space-3); font-size: var(--font-size-body); line-height: 22px; color: var(--text-2); }
/* 一屏里的几行小题：第二行起上面留一条分隔线；滚动定位时让开顶栏 */
.qblock { margin-top: var(--space-6); scroll-margin-top: calc(var(--van-nav-bar-height) + env(safe-area-inset-top) + var(--space-3)); }
.qblock + .qblock { padding-top: var(--space-5); border-top: 1px solid var(--divider); }
.stem { font-size: var(--font-size-title); font-weight: var(--font-weight-semibold); line-height: 26px; color: var(--text-1); }
.stem-d { margin-top: var(--space-1); font-size: var(--font-size-aux); line-height: 20px; color: var(--text-3); }
.opts { display: grid; gap: var(--space-3); margin-top: var(--space-4); }
.sub { display: block; font-size: var(--font-size-aux); font-weight: var(--font-weight-regular); line-height: 20px; color: var(--text-3); }
.qopt.sel .sub { color: var(--primary-text); }
.area-btn > svg { color: var(--text-3); }
.area-btn.sel > svg { color: var(--primary); }
.birth-pick :deep(.van-picker-column__item) { font-size: var(--font-size-title); }
.birth-pick :deep(.van-picker__confirm) { min-width: 72px; font-size: var(--font-size-section); font-weight: var(--font-weight-semibold); }
.bottom-bar { gap: var(--space-3); }
.prev { flex: 1; }
.next { flex: 2; }
.num { margin-top: var(--space-6); }
.num-row { display: flex; align-items: stretch; gap: var(--space-3); }
.num-box { flex: 1; display: flex; align-items: center; justify-content: center; gap: var(--space-1); min-height: 64px; border: 1px solid var(--primary); border-radius: var(--radius-card); background: var(--bg-card); }
.num-box.err { border-color: var(--danger-text, var(--warning-text)); }
.num-in { width: 4.5em; min-width: 0; border: 0; background: none; text-align: center; font-size: 32px; font-weight: var(--font-weight-semibold); line-height: 40px; color: var(--text-1); }
.num-in::placeholder { font-size: var(--font-size-section); font-weight: var(--font-weight-regular); color: var(--text-3); }
.num-unit { font-size: var(--font-size-section); color: var(--text-2); }
.num-tip { margin-top: var(--space-2); font-size: var(--font-size-aux); line-height: 20px; color: var(--text-3); text-align: center; }
.num-tip.err { color: var(--danger-text, var(--warning-text)); }
.mtx { display: grid; gap: var(--space-3); margin-top: var(--space-4); }
.mrow { padding: var(--space-3) var(--space-4); background: var(--bg-card); border: 1px solid var(--border); border-radius: var(--radius-card); }
.mrow-t { font-size: var(--font-size-section); font-weight: var(--font-weight-medium); line-height: 24px; color: var(--text-1); }
.mcells { display: grid; grid-template-columns: repeat(3, 1fr); gap: var(--space-2); margin-top: var(--space-2); }
.mcell { min-height: 48px; padding: 0 var(--space-1); border: 1px solid var(--border); border-radius: var(--radius-control); background: var(--bg-card); font-size: var(--font-size-body); font-weight: var(--font-weight-medium); color: var(--text-1); }
.mcell:active { background: var(--bg-hover); }
.mcell.sel { border-color: var(--primary); background: var(--primary-bg); color: var(--primary-text); }
/* 「看情况」的追问：两列小按钮（高度仍不低于 44px） */
.mfollow { margin-top: var(--space-3); padding: var(--space-3); border-radius: var(--radius-control); background: var(--bg-page); }
.mfollow-t { font-size: var(--font-size-aux); line-height: 20px; color: var(--text-2); }
.mfollow-opts { display: grid; grid-template-columns: repeat(2, 1fr); gap: var(--space-2); margin-top: var(--space-2); }
.mfo { min-height: 44px; padding: 0 var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-control); background: var(--bg-card); font-size: var(--font-size-body); color: var(--text-1); }
.mfo:active { background: var(--bg-hover); }
.mfo.sel { border-color: var(--primary); background: var(--primary-bg); color: var(--primary-text); font-weight: var(--font-weight-medium); }
.mnote { margin-top: var(--space-2); padding: var(--space-2) var(--space-3); border-radius: var(--radius-control); background: var(--bg-page); }
.city-tip { padding: var(--space-1) var(--space-4) var(--space-2); font-size: var(--font-size-aux); line-height: 20px; color: var(--text-3); text-align: center; }
/* 地区点选：每一行高一点，好点 */
.area-pick :deep(.van-cascader__option) { min-height: 48px; font-size: var(--font-size-section); }

/* 提交中：盖住题目和底部栏（顶栏留着），浅灰底上一张白卡片，逐步显示匹配进度 */
.analyzing { position: fixed; inset: 0; z-index: 45; max-width: 750px; margin: 0 auto; padding: calc(var(--van-nav-bar-height) + env(safe-area-inset-top) + var(--space-4)) var(--space-page) 0; background: var(--bg-page); }
.analyzing .acard { display: flex; flex-direction: column; padding: var(--space-6) var(--space-card); }
.a-spin { align-self: center; --van-loading-spinner-color: var(--primary); }
.a-t { margin-top: var(--space-4); font-size: var(--font-size-title); font-weight: var(--font-weight-semibold); color: var(--text-1); text-align: center; }
.a-d { margin-top: var(--space-1); font-size: var(--font-size-aux); color: var(--text-3); text-align: center; }
.a-steps { display: grid; gap: var(--space-3); margin-top: var(--space-6); }
.a-steps li { display: flex; align-items: center; gap: var(--space-2); font-size: var(--font-size-body); color: var(--text-3); transition: color .2s; }
.a-steps li.done { color: var(--text-2); }
.a-steps li.now { color: var(--text-1); font-weight: var(--font-weight-medium); }
.mk { flex: none; display: grid; place-items: center; width: 16px; height: 16px; color: var(--success-text); }
.mk i { width: 6px; height: 6px; border-radius: 50%; background: var(--border); }
.now .mk i { background: var(--primary); }
.a-bar { margin-top: var(--space-6); }
.a-foot { margin-top: var(--space-2); font-size: var(--font-size-aux); color: var(--text-3); }
.fade-enter-active, .fade-leave-active { transition: opacity .25s; }
.fade-enter-from, .fade-leave-to { opacity: 0; }
</style>
