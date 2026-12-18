import type { MatrixChoice, QuizAnswer, QuizQuestion } from '@shitu/api-client'

/** 区域题的本地答案：名称提交给后端；code 是区县的行政区划码，只在本机用来回显选择器 */
export interface PickedArea {
  province: string
  city: string
  district: string
  town?: string
  code?: string
}

/** 本地暂存的一行小题的回答（单选 / 多选 / 区域 / 数字 / 矩阵都放这里） */
export interface PickedAnswer {
  code?: string
  /** 旧题库的地域锁定题（题库 v3 不用） */
  region?: string
  codes?: string[]
  area?: PickedArea
  number?: number
  /** 年龄题选的出生年月 YYYY-MM：只留在本机用来回显，提交给后端的只有换算出来的年龄 */
  birth?: string
  matrix?: Record<string, MatrixChoice>
  notes?: Record<string, string>
}

export type AnswerMap = Record<number, PickedAnswer>

/** 一道大题（一屏）：同一个 groupNo 的几行小题 */
export interface QuizGroup {
  no: number
  questions: QuizQuestion[]
}

/** 矩阵题固定三列（接受 / 不接受 / 看情况） */
export const MATRIX_COLUMNS: { value: MatrixChoice; label: string }[] = [
  { value: 'ACCEPT', label: '接受' },
  { value: 'REJECT', label: '不接受' },
  { value: 'DEPENDS', label: '看情况' },
]
const MATRIX_VALUES: string[] = MATRIX_COLUMNS.map((c) => c.value)

/** 旧题库矩阵追问自由填写的字数上限 */
export const NOTE_MAX = 50
/** 按出生年月算周岁（按月算：生日那个月到了就算满） */
export function ageFromBirth(year: number, month: number, now = new Date()): number {
  return now.getFullYear() - year - (now.getMonth() + 1 < month ? 1 : 0)
}

/** 生日选择器里能选的年份（从大到小）：覆盖 min–max 周岁 */
export function birthYears(min: number, max: number, now = new Date()): number[] {
  const out: number[] = []
  for (let y = now.getFullYear() - min; y >= now.getFullYear() - max - 1; y--) out.push(y)
  return out
}

export function numberRange(q: QuizQuestion): { min: number; max: number; unit: string } {
  return { min: q.config?.min ?? 18, max: q.config?.max ?? 60, unit: q.config?.unit ?? '' }
}

/** 大题号：题库 v3 用 groupNo；旧题库没有，一行就是一题 */
export function groupNoOf(q: QuizQuestion): number {
  return q.groupNo && q.groupNo > 0 ? q.groupNo : q.seq
}

/** 按大题号把小题分成几屏（大题按题号、小题按行号排） */
export function groupQuestions(questions: QuizQuestion[]): QuizGroup[] {
  const map = new Map<number, QuizQuestion[]>()
  for (const q of questions) {
    const no = groupNoOf(q)
    const list = map.get(no)
    if (list) list.push(q)
    else map.set(no, [q])
  }
  return [...map.entries()]
    .sort((a, b) => a[0] - b[0])
    .map(([no, qs]) => ({ no, questions: qs.sort((a, b) => a.seq - b.seq) }))
}

/** 矩阵题「看情况」追问的固定选项（没配置 = 旧题库的自由填写） */
export function followUpOptions(q: QuizQuestion): { code: string; label: string }[] {
  return q.config?.followUpOptions ?? []
}

/** 这一行小题是否已经答完整（多选至少一个且不超上限、区域选到区县、数字在范围内、矩阵每行都选了、单选选项存在） */
export function isAnswered(q: QuizQuestion, a: PickedAnswer | undefined): boolean {
  if (!a) return false
  switch (q.questionType) {
    case 'NUMBER': {
      const { min, max } = numberRange(q)
      return a.number != null && Number.isInteger(a.number) && a.number >= min && a.number <= max
    }
    case 'MATRIX':
      return q.options.length > 0 && q.options.every((row) => MATRIX_VALUES.includes(a.matrix?.[row.code] ?? ''))
    case 'MULTI': {
      const codes = a.codes ?? []
      if (!codes.length || !codes.every((c) => q.options.some((o) => o.code === c))) return false
      if (q.config?.maxPick && codes.length > q.config.maxPick) return false
      return !(codes.length > 1 && (q.config?.exclusive ?? []).some((x) => codes.includes(x)))
    }
    case 'AREA':
      return !!a.area && !!a.area.province?.trim() && !!a.area.city?.trim() && !!a.area.district?.trim()
    default:
      return !!a.code && q.options.some((o) => o.code === a.code)
  }
}

/** 追问判断用：这行小题选中的编码（只有单选 / 多选有） */
function pickedCodes(q: QuizQuestion, a: PickedAnswer | undefined): string[] | null {
  if (!isAnswered(q, a)) return null
  if (q.questionType === 'MULTI') return a?.codes ?? null
  if (q.questionType === 'NUMBER' || q.questionType === 'MATRIX' || q.questionType === 'AREA') return null
  return a?.code ? [a.code] : null
}

/**
 * 这行小题要不要出现（config.showIf，规则与后端 ProfileBuilder.visible 一致）：
 * 被依赖的小题自己没出现或没答 → 不出现；codes 有值时要选中其中之一；notCodes 有值时一个都不能选中。
 */
export function isVisible(q: QuizQuestion, questions: QuizQuestion[], answers: AnswerMap, depth = 0): boolean {
  const s = q.config?.showIf
  if (!s || !s.field) return true
  if (depth > 8) return false
  const dep = questions.find((x) => x.profileField === s.field && x.seq !== q.seq)
  if (!dep || !isVisible(dep, questions, answers, depth + 1)) return false
  const got = pickedCodes(dep, answers[dep.seq])
  if (!got) return false
  if (s.codes?.length && !got.some((c) => s.codes!.includes(c))) return false
  return !(s.notCodes?.length && got.some((c) => s.notCodes!.includes(c)))
}

/** 去掉答案里已经不合法的部分（选项下线了、数字超范围等），没答完的矩阵 / 多选保留已选的部分；整份都不能用返回 null */
function sanitize(q: QuizQuestion, a: PickedAnswer | undefined): PickedAnswer | null {
  if (!a || typeof a !== 'object') return null
  switch (q.questionType) {
    case 'NUMBER':
      return isAnswered(q, a) ? (a.birth ? { number: a.number, birth: a.birth } : { number: a.number }) : null
    case 'MATRIX': {
      const matrix: Record<string, MatrixChoice> = {}
      const notes: Record<string, string> = {}
      const fixed = followUpOptions(q)
      for (const row of q.options) {
        const v = a.matrix?.[row.code]
        if (!v || !MATRIX_VALUES.includes(v)) continue
        matrix[row.code] = v
        const n = a.notes?.[row.code]
        if (v === 'DEPENDS' && typeof n === 'string' && n && (!fixed.length || fixed.some((f) => f.code === n))) notes[row.code] = n
      }
      if (!Object.keys(matrix).length) return null
      return Object.keys(notes).length ? { matrix, notes } : { matrix }
    }
    case 'MULTI': {
      const codes = Array.isArray(a.codes) ? a.codes.filter((c) => q.options.some((o) => o.code === c)) : []
      return codes.length ? { codes } : null
    }
    case 'AREA':
      return isAnswered(q, a) ? { area: a.area } : null
    default:
      return isAnswered(q, a) ? (a.region ? { code: a.code, region: a.region } : { code: a.code }) : null
  }
}

/**
 * 整理本地答案：丢掉题库里已经没有的题、不合法的内容，以及不该出现的追问小题的旧答案
 * （比如通勤从「看情况」改成「60分钟内」，后面两道追问的答案一起清掉）。
 */
export function pruneAnswers(questions: QuizQuestion[], answers: AnswerMap): AnswerMap {
  const out: AnswerMap = {}
  for (const q of [...questions].sort((a, b) => a.seq - b.seq)) {
    if (!isVisible(q, questions, out)) continue
    const a = sanitize(q, answers[q.seq])
    if (a) out[q.seq] = a
  }
  return out
}

/** 提交给后端的答案：只交出现了并且答完整的小题 */
export function toAnswerList(questions: QuizQuestion[], answers: AnswerMap): QuizAnswer[] {
  const clean = pruneAnswers(questions, answers)
  const out: QuizAnswer[] = []
  for (const q of questions) {
    const a = clean[q.seq]
    if (!a || !isAnswered(q, a)) continue
    const one: QuizAnswer = { seq: q.seq }
    switch (q.questionType) {
      case 'NUMBER':
        one.number = a.number
        break
      case 'MATRIX':
        one.matrix = a.matrix
        if (a.notes && Object.keys(a.notes).length) one.notes = a.notes
        break
      case 'MULTI':
        one.codes = a.codes
        break
      case 'AREA': {
        const r = a.area!
        const town = r.town?.trim()
        one.area = { province: r.province.trim(), city: r.city.trim(), district: r.district.trim(), ...(town ? { town } : {}) }
        break
      }
      default:
        one.code = a.code
        if (a.region) one.region = a.region
    }
    out.push(one)
  }
  return out.sort((a, b) => a.seq - b.seq)
}

/** 这一屏里第一行还没答完的小题（没有 = 这一屏答完了） */
export function firstMissing(group: QuizGroup, questions: QuizQuestion[], answers: AnswerMap): QuizQuestion | null {
  return group.questions.find((q) => isVisible(q, questions, answers) && !isAnswered(q, answers[q.seq])) ?? null
}

/** 第一屏还有没答完的是第几屏（从 0 数）；全答完返回 -1 */
export function firstMissingGroup(groups: QuizGroup[], questions: QuizQuestion[], answers: AnswerMap): number {
  return groups.findIndex((g) => !!firstMissing(g, questions, answers))
}

/** 某个画像字段在第几屏（从 0 数）；找不到返回 0 */
export function groupIndexOf(groups: QuizGroup[], profileField: string): number {
  const i = groups.findIndex((g) => g.questions.some((q) => q.profileField === profileField))
  return i < 0 ? 0 : i
}

/** 用大白话告诉求职者这行小题还差什么 */
export function missingHint(q: QuizQuestion, a: PickedAnswer | undefined): string {
  switch (q.questionType) {
    case 'NUMBER': {
      const { min, max, unit } = numberRange(q)
      if (q.config?.input === 'BIRTH_YM') return '还没选你的生日，点一下选出生的年和月'
      return q.profileField === 'age' ? `请填你的年龄（${min}–${max} 岁）` : `请填 ${min}–${max} ${unit}之间的数`
    }
    case 'MATRIX': {
      const row = q.options.find((r) => !a?.matrix?.[r.code])
      return row ? `「${row.label}」还没选，接受、不接受、看情况选一个` : '每一行都要选一个'
    }
    case 'AREA':
      return '还没选你现在住哪儿，要选到区 / 县'
    default:
      break
  }
  switch (q.profileField) {
    case 'job_history':
      return '先选一下做过哪些工作，没做过就选「都没做过」'
    case 'job_reject':
      return '有没有不想做的工作？没有就选「没有」'
    case 'last_salary':
      return '还没选上一份工作每月到手多少'
    case 'salary_floor':
      return '还没选至少到手多少才考虑'
    case 'commute':
      return '还没选上班最远能接受多久'
    case 'living_plan':
      return '还没选上班后打算住哪儿'
    case 'available_time':
      return '还没选最快什么时候能到岗'
    case 'health':
      return '还没选身体情况，不方便说可以选最后一个'
    default:
      return `还有一题没选：${q.stem}`
  }
}

/** 已回答的小题用一两句短话概括（答题页「已回答」、结果页「你的求职要求」）；没答完返回空数组 */
export function answerTexts(q: QuizQuestion, a: PickedAnswer | undefined): string[] {
  if (!a || !isAnswered(q, a)) return []
  const optLabel = (code: string | undefined) => q.options.find((o) => o.code === code)?.label ?? ''
  switch (q.questionType) {
    case 'NUMBER':
      return [`${a.number} ${numberRange(q).unit}`.trim()]
    case 'MATRIX': {
      const pick = (v: MatrixChoice) => q.options.filter((r) => a.matrix?.[r.code] === v).map((r) => r.label)
      const no = pick('REJECT')
      const maybe = pick('DEPENDS')
      const out: string[] = []
      if (no.length) out.push(`不接受：${no.join('、')}`)
      if (maybe.length) out.push(`看情况：${maybe.join('、')}`)
      return out.length ? out : ['这些工作条件都接受']
    }
    case 'MULTI': {
      const codes = a.codes ?? []
      const only = (q.config?.exclusive ?? []).find((x) => codes.includes(x))
      if (only) return [q.profileField === 'job_reject' ? '没有不想做的工作' : optLabel(only)]
      const names = codes.map(optLabel).filter(Boolean).join('、')
      return [q.profileField === 'job_reject' ? `不想做：${names}` : q.profileField === 'job_history' ? `做过：${names}` : names]
    }
    case 'AREA': {
      const r = a.area!
      return [`现在住：${[r.city === r.province ? '' : r.city, r.district, r.town?.trim()].filter(Boolean).join(' ')}`]
    }
    default: {
      const l = optLabel(a.code)
      if (!l) return []
      if (a.region) return [`锁定 ${a.region}`]
      switch (q.profileField) {
        case 'last_salary':
          return [`上一份到手：${l}`]
        case 'salary_floor':
          return [`工资要求：${l}`]
        case 'commute':
          return [`上班路上：${l}`]
        case 'relocate':
          return [`最远能到：${l}`]
        case 'available_time':
          return [`到岗：${l}`]
        case 'health':
          return [`身体：${l}`]
        default:
          return [l]
      }
    }
  }
}
