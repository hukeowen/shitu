import {
  dictLabel,
  useDict,
  type QuizOption,
  type QuizQuestion,
  type QuizQuestionConfig,
  type QuizQuestionType,
  type QuizShowIf,
} from '@shitu/api-client'

/**
 * 题库画像字段（与后端 QuizService.validate / ProfileBuilder 一致）。
 * 题库 v3（D-65）：7 道大题、按小题一行一行存（groupNo 归大题），字段见 V3_FIELDS；
 * 旧题库（v1 / v2）的字段只在查看、回滚归档版本时用到。一套题里有「做过的工种」就按 v3 规则校验（后端同样这么判断）。
 */
export interface ValueOption {
  value: string
  label: string
}

/**
 * 选项取值方式：
 * enum 画像值枚举 / range 旧工资题（最低–最高）/ number 旧经验题（年限）/ input 数字输入题（年龄）/ matrix 矩阵题 /
 * salary 工资档（档位 + 该档到手区间）/ job 工种多选（编码就是工种）/ area 区域选择（没有选项）
 */
export type FieldKind = 'enum' | 'range' | 'number' | 'input' | 'matrix' | 'salary' | 'job' | 'area'

export interface FieldMeta {
  field: string
  label: string
  desc: string
  kind: FieldKind
  /** 题库 v3 的字段 */
  v3?: boolean
  /** 旧题库：必须为硬过滤题 */
  hardOnly?: boolean
  /** 只能用这个题型；没写 = 判断题或单选题 */
  fixedType?: QuizQuestionType
  /** 新增这道题时默认的匹配作用 */
  role?: 'HARD_FILTER' | 'SOFT_WEIGHT'
  values?: () => ValueOption[]
}

const { options: dictOptions } = useDict()
/** 整个字典类型作为取值 */
const dictAll = (type: string, extra: ValueOption[] = [], skip: string[] = []) => () => [
  ...dictOptions(type).filter((o) => !skip.includes(o.value)),
  ...extra,
]
const fromDict = (type: string, values: string[], extra: ValueOption[] = []) => () => [
  ...values.map((v) => ({ value: v, label: dictLabel(type, v) })),
  ...extra,
]

/** 第 1 题「都没做过」、「没有（绝对不想做的）」的固定编码（后端 ProfileBuilder.CODE_NONE_DONE / CODE_NONE） */
export const CODE_NONE_DONE = 'NONE_DONE'
export const CODE_NONE = 'NONE'
/** 工资档「不确定」的取值：不用填到手区间 */
export const SALARY_UNKNOWN = 'UNKNOWN'

export const V3_FIELDS: FieldMeta[] = [
  {
    field: 'job_history',
    label: '做过的工种',
    desc: '多选：做过的工种软加分；选「都没做过」按新手处理，优先推新手友好、提供培训的岗位。题库 v4 起用三个大类（GRP_LINE / GRP_SKILLED / GRP_OTHER，后台展开成具体工种），求职者一屏最多看到 4 个选项',
    kind: 'job',
    v3: true,
    fixedType: 'MULTI',
    role: 'SOFT_WEIGHT',
    values: dictAll('JobType', [{ value: 'GRP_LINE', label: '流水线普工（大类）' }, { value: 'GRP_SKILLED', label: '带技术的工种（大类）' }, { value: 'GRP_OTHER', label: '其他（大类）' }, { value: CODE_NONE_DONE, label: '都没做过' }]),
  },
  {
    field: 'job_reject',
    label: '绝对不做的工种',
    desc: '多选：岗位的工种标签命中其中任何一个就不推荐（硬过滤）；选「没有」不过滤',
    kind: 'job',
    v3: true,
    fixedType: 'MULTI',
    role: 'HARD_FILTER',
    values: dictAll('JobType', [{ value: 'GRP_LINE', label: '流水线普工（大类）' }, { value: 'GRP_SKILLED', label: '带技术的工种（大类）' }, { value: 'GRP_OTHER', label: '其他（大类）' }, { value: CODE_NONE, label: '没有' }]),
  },
  {
    field: 'last_salary',
    label: '上一份到手',
    desc: '单选：上一份工作每月到手的档位。企业侧只能看到这个档位；每档要填到手区间（元 / 月）',
    kind: 'salary',
    v3: true,
    role: 'SOFT_WEIGHT',
    values: dictAll('SalaryRange'),
  },
  {
    field: 'salary_floor',
    label: '最低到手要求',
    desc: '单选：至少到手多少才考虑（底线，不是期望）。只用于匹配，企业侧不显示金额；选「不确定」取上一份的档，两个都不确定按候选岗位到手工资的中位数',
    kind: 'salary',
    v3: true,
    role: 'SOFT_WEIGHT',
    values: dictAll('SalaryRange'),
  },
  {
    field: 'current_area',
    label: '现居区域',
    desc: '区域选择：省、市、区县必选，镇街选填；用来估算通勤，没有选项',
    kind: 'area',
    v3: true,
    fixedType: 'AREA',
    role: 'SOFT_WEIGHT',
  },
  { field: 'commute', label: '通勤接受度', desc: '单选：最远能接受多久的通勤；选「看情况」不做通勤过滤', kind: 'enum', v3: true, role: 'SOFT_WEIGHT', values: dictAll('CommuteAccept') },
  { field: 'commute_cond', label: '通勤追问', desc: '单选（追问）：通勤选了「看情况」才出现，只给中性选项', kind: 'enum', v3: true, role: 'SOFT_WEIGHT', values: dictAll('CommuteCond') },
  { field: 'relocate', label: '外派范围', desc: '单选（追问）：通勤追问选了「可以外派」才出现；没选外派的不推跨市岗位，范围说不清的只推省内', kind: 'enum', v3: true, role: 'HARD_FILTER', values: dictAll('RelocateAccept', [], ['NONE']) },
  { field: 'age', label: '年龄', desc: '数字题：按岗位年龄要求硬过滤，不展示给企业侧。题库 v3 的范围只能在 18–60 岁之间', kind: 'input', v3: true, fixedType: 'NUMBER', role: 'HARD_FILTER' },
  {
    field: 'work_conditions',
    label: '工作条件接受度',
    desc: '矩阵题：每行一个条件，求职者选 接受 / 不接受 / 看情况（固定三列）。「不接受」夜班、站班、体力活的，对应岗位不推荐；「看情况」的追问用固定选项，不让打字',
    kind: 'matrix',
    v3: true,
    fixedType: 'MATRIX',
    role: 'HARD_FILTER',
    values: dictAll('WorkCondition'),
  },
  { field: 'living_plan', label: '居住安排', desc: '单选：上班后打算住哪儿。选「住厂里宿舍」而岗位不提供宿舍的不推荐。题库 v4 起不再问这道题（可以不设）', kind: 'enum', v3: true, role: 'SOFT_WEIGHT', values: dictAll('LivingPlan') },
  { field: 'health', label: '身体情况', desc: '单选：身体情况能不能正常上班。只问能不能干活，不问病名；不参与过滤和打分，对接的招聘老师能看到（可以不设）', kind: 'enum', v3: true, role: 'SOFT_WEIGHT', values: dictAll('Health') },
  { field: 'available_time', label: '到岗时间', desc: '单选：最快什么时候能到岗。比岗位最晚到岗要求晚的不推荐；「还不确定」按一周内处理', kind: 'enum', v3: true, role: 'HARD_FILTER', values: dictAll('AvailableTime') },
]

/** 旧题库（v1 / v2）的字段：只用于查看和回滚归档版本 */
export const LEGACY_FIELDS: FieldMeta[] = [
  {
    field: 'accept_factory',
    label: '进厂意愿（旧）',
    desc: '硬过滤：不接受进厂的用户只匹配厂外岗位',
    kind: 'enum',
    hardOnly: true,
    values: () => [
      { value: 'YES', label: '接受' },
      { value: 'MAYBE', label: '可以试试' },
      { value: 'NO', label: '不接受' },
    ],
  },
  {
    field: 'locked_region',
    label: '地域锁定（旧）',
    desc: '硬过滤：选「锁定」的选项须勾选「需选城市」',
    kind: 'enum',
    hardOnly: true,
    values: () => [
      { value: 'LOCKED', label: '锁定城市' },
      { value: 'ANY', label: '不限' },
    ],
  },
  { field: 'expect_job_type', label: '想做的工种（旧）', desc: '软打分：工种匹配', kind: 'enum', values: dictAll('JobType', [{ value: 'ANY', label: '都可以' }]) },
  { field: 'expect_salary', label: '工资要求（旧）', desc: '旧题库的工资区间题', kind: 'range' },
  { field: 'shift_pref', label: '班次（单选，旧）', desc: '软打分：班次匹配', kind: 'enum', values: fromDict('ShiftType', ['DAY', 'TWO_SHIFT', 'NIGHT', 'LONG_DAY']) },
  { field: 'age', label: '年龄', desc: '数字题：范围只能在 16–65 岁之间', kind: 'input', fixedType: 'NUMBER' },
  {
    field: 'shift_matrix',
    label: '班次接受度（旧）',
    desc: '矩阵题：每行一种班次，求职者选 接受 / 不接受 / 看情况（固定三列）',
    kind: 'matrix',
    fixedType: 'MATRIX',
    values: fromDict('ShiftType', ['DAY', 'TWO_SHIFT', 'NIGHT', 'LONG_DAY']),
  },
  {
    field: 'dorm_req',
    label: '住宿（旧）',
    desc: '软打分：住宿匹配',
    kind: 'enum',
    values: () => [
      { value: 'NEEDED', label: '需要住宿' },
      { value: 'NOT_NEEDED', label: '不需要住宿（新）' },
      { value: 'REQUIRED', label: '必须有宿舍' },
      { value: 'SMALL_ROOM', label: '4 人间以内' },
      { value: 'AIRCON', label: '要有空调' },
      { value: 'NONE', label: '不需要住宿' },
    ],
  },
  { field: 'work_years', label: '经验（旧）', desc: '软打分：从业年限，每个选项填整数年限', kind: 'number' },
]

/** 题库 v3 必须有的题（后端 ProfileBuilder.V3_REQUIRED；三道追问和「上一份到手」可以不设） */
export const V3_REQUIRED = ['job_history', 'salary_floor', 'current_area', 'commute', 'age', 'work_conditions', 'available_time']
export const LEGACY_REQUIRED = ['accept_factory', 'locked_region']

/** 这套题是不是题库 v3 的结构：有「做过的工种」，或者是空的 / 只有两套都有的字段（按新结构建） */
export function isV3(qs: { profileField: string }[]): boolean {
  if (qs.some((q) => q.profileField === 'job_history')) return true
  return !qs.some((q) => LEGACY_FIELDS.some((f) => f.field === q.profileField && f.field !== 'age'))
}
export function fieldsOf(v3: boolean): FieldMeta[] {
  return v3 ? V3_FIELDS : LEGACY_FIELDS
}
/** 按字段名找说明：v3 优先，找不到再找旧字段（年龄两边都有，规则按所在题库区分） */
export function fieldMeta(f: string, v3 = true): FieldMeta | undefined {
  const [a, b] = v3 ? [V3_FIELDS, LEGACY_FIELDS] : [LEGACY_FIELDS, V3_FIELDS]
  return a.find((m) => m.field === f) ?? b.find((m) => m.field === f)
}
export function fieldLabel(f: string): string {
  return fieldMeta(f)?.label ?? (dictLabel('QuizProfileField', f) || f)
}

export const QUESTION_TYPES: ValueOption[] = [
  { value: 'JUDGE', label: '判断题' },
  { value: 'CHOICE', label: '单选题' },
  { value: 'MULTI', label: '多选题' },
  { value: 'AREA', label: '区域选择' },
  { value: 'NUMBER', label: '数字题' },
  { value: 'MATRIX', label: '矩阵题' },
]
export const typeLabel = (t: string) => QUESTION_TYPES.find((x) => x.value === t)?.label ?? t
/** 某个画像字段能选的题型：固定题型的字段只有一个，其余只能是判断 / 单选 */
export function typesFor(field: string, v3 = true): ValueOption[] {
  const fixed = fieldMeta(field, v3)?.fixedType
  return QUESTION_TYPES.filter((t) => (fixed ? t.value === fixed : t.value === 'JUDGE' || t.value === 'CHOICE'))
}
/** 没有选项的题型 */
export const noOptions = (t: QuizQuestionType) => t === 'NUMBER' || t === 'AREA'
/** 矩阵题固定三列（求职者端按钮文字） */
export const MATRIX_COLUMNS = ['接受', '不接受', '看情况']
/** 年龄范围：题库 v3 只收 18–60；旧题库 16–65 */
export const ageRange = (v3: boolean) => (v3 ? { min: 18, max: 60 } : { min: 16, max: 65 })
export const FOLLOW_UP_MAX = 30
export const FOLLOW_UP_OPTIONS_MAX = 6
export const MAX_PICK_LIMIT = 10
export const MATCH_ROLES: ValueOption[] = [
  { value: 'HARD_FILTER', label: '硬过滤' },
  { value: 'SOFT_WEIGHT', label: '软打分' },
]
/** 题库版本状态：色调同引擎参数的 VersionStatus（components/StatusTag.vue），共享状态标签 .status-tag--* */
export const QUIZ_STATUS: Record<string, { label: string; tone: 'success' | 'info' | 'neutral' }> = {
  ACTIVE: { label: '生效中', tone: 'success' },
  DRAFT: { label: '草稿', tone: 'info' },
  ARCHIVED: { label: '已归档', tone: 'neutral' },
}

/** 大题最多 7 道（旧题库：题目最多 7 道）；题库 v3 小题最多 16 行 */
export const MAX_QUESTIONS = 7
export const MAX_GROUPS = 7
export const MAX_ROWS = 16
export const MIN_OPTIONS = 2
export const MAX_OPTIONS = 8
export const STEM_MAX = 100

/** 大题号：没有或不合法时等于行号（旧题库） */
export const groupOf = (q: { groupNo?: number | null; seq: number }) => (q.groupNo && q.groupNo > 0 ? q.groupNo : q.seq)
/** 一套题有几道大题 */
export const groupCount = (qs: { groupNo?: number | null; seq: number }[]) => new Set(qs.map(groupOf)).size

// ---------- 编辑模型 ----------

/** 编辑中的选项 */
export interface EditOption {
  key: number
  code: string
  label: string
  sub: string
  value: string
  min: number | undefined
  max: number | undefined
  needRegion: boolean
}
export interface EditFollowUp {
  key: number
  code: string
  label: string
}
export interface EditQuestion {
  key: number
  /** 大题号 1–7（旧题库不用，保存时不传） */
  groupNo: number
  questionType: QuizQuestionType
  stem: string
  hint: string
  profileField: string
  matchRole: 'HARD_FILTER' | 'SOFT_WEIGHT'
  /** 单选 / 多选题的选项；矩阵题的行 */
  options: EditOption[]
  /** 数字题 */
  min: number | undefined
  max: number | undefined
  unit: string
  /** 年龄题让求职者选出生年月、自动换算年龄（题库 v4，config.input = BIRTH_YM） */
  birth: boolean
  /** 矩阵题选「看情况」时的追问题干，和追问的固定选项（空 = 自由填写，旧题库的做法） */
  followUp: string
  followUpOptions: EditFollowUp[]
  /** 多选题：最多选几个（空 = 不限）、互斥选项编码、选项是否由在招岗位的工种自动生成 */
  maxPick: number | undefined
  exclusive: string[]
  dynamic: boolean
  /** 出现条件：依赖哪道小题（画像字段，空 = 总是出现），选了哪些才出现 / 选了哪些就不出现 */
  showIfField: string
  showIfCodes: string[]
  showIfNotCodes: string[]
}

let seq = 0
export const nextKey = () => ++seq

export function toEditOption(o: QuizOption): EditOption {
  return {
    key: nextKey(),
    code: o.code ?? '',
    label: o.label ?? '',
    sub: o.sub ?? '',
    value: o.value == null ? '' : String(o.value),
    min: o.min ?? undefined,
    max: o.max ?? undefined,
    needRegion: o.needRegion === true,
  }
}
const TYPES: QuizQuestionType[] = ['JUDGE', 'CHOICE', 'NUMBER', 'MATRIX', 'MULTI', 'AREA']
export function toEditQuestion(q: QuizQuestion): EditQuestion {
  const c = q.config
  return {
    key: nextKey(),
    groupNo: groupOf(q),
    questionType: TYPES.includes(q.questionType) ? q.questionType : 'CHOICE',
    stem: q.stem ?? '',
    hint: q.hint ?? '',
    profileField: q.profileField,
    matchRole: q.matchRole === 'HARD_FILTER' ? 'HARD_FILTER' : 'SOFT_WEIGHT',
    options: (q.options ?? []).map(toEditOption),
    min: c?.min ?? undefined,
    max: c?.max ?? undefined,
    unit: c?.unit ?? '',
    birth: c?.input === 'BIRTH_YM',
    followUp: c?.followUp ?? '',
    followUpOptions: (c?.followUpOptions ?? []).map((o) => ({ key: nextKey(), code: o.code ?? '', label: o.label ?? '' })),
    maxPick: c?.maxPick ?? undefined,
    exclusive: [...(c?.exclusive ?? [])],
    dynamic: c?.dynamic === 'JOB_TAGS',
    showIfField: c?.showIf?.field ?? '',
    showIfCodes: [...(c?.showIf?.codes ?? [])],
    showIfNotCodes: [...(c?.showIf?.notCodes ?? [])],
  }
}

const opt = (code: string, label: string): EditOption => ({ key: nextKey(), code, label, sub: '', value: code, min: undefined, max: undefined, needRegion: false })

/** 把题目换成所选画像字段的默认内容（新增题目、切换画像字段时用） */
export function resetForType(q: EditQuestion, v3: boolean) {
  const meta = fieldMeta(q.profileField, v3)
  if (meta?.fixedType) q.questionType = meta.fixedType
  else if (q.questionType !== 'JUDGE' && q.questionType !== 'CHOICE') q.questionType = 'CHOICE'
  // 换了字段，原来的多选参数、追问选项不再适用
  if (q.questionType !== 'MULTI') Object.assign(q, { maxPick: undefined, exclusive: [], dynamic: false })
  if (q.questionType !== 'MATRIX') Object.assign(q, { followUp: '', followUpOptions: [] })
  if (q.questionType === 'NUMBER') {
    const r = ageRange(v3)
    q.options = []
    q.min ??= r.min
    q.max ??= r.max
    q.unit ||= '岁'
  } else if (q.questionType === 'AREA') {
    q.options = []
  } else if (q.questionType === 'MATRIX') {
    q.options = (meta?.values?.() ?? []).map((v) => opt(v.value, v.label))
    q.followUp ||= '什么情况下可以？'
    if (v3 && !q.followUpOptions.length) q.followUpOptions = dictOptions('ConditionFollowUp').map((o) => ({ key: nextKey(), code: o.value, label: o.label }))
  } else if (q.questionType === 'MULTI') {
    // 工种多选：工种由在招岗位自动生成，库里只存排在最后的固定选项
    const none = q.profileField === 'job_reject' ? opt(CODE_NONE, '没有') : opt(CODE_NONE_DONE, '都没做过')
    q.options = [opt('OTHER', '其他'), none]
    q.exclusive = [none.code]
    q.dynamic = true
    q.maxPick = q.profileField === 'job_history' ? 3 : undefined
  } else if (q.options.length < 2) {
    while (q.options.length < 2) q.options.push(blankOption(q.options, v3))
  }
}

/** 下一个未使用的选项编码 A–H（旧题库） */
export function nextCode(opts: EditOption[]): string {
  const used = new Set(opts.map((o) => o.code.trim().toUpperCase()))
  for (const c of 'ABCDEFGH') if (!used.has(c)) return c
  return ''
}

/** 新选项：旧题库自动给 A–H 编码；题库 v3 的编码跟着画像值走，先留空 */
export function blankOption(opts: EditOption[], v3: boolean): EditOption {
  return { key: nextKey(), code: v3 ? '' : nextCode(opts), label: '', sub: '', value: '', min: undefined, max: undefined, needRegion: false }
}

export function blankQuestion(field: string, v3: boolean, groupNo: number): EditQuestion {
  const meta = fieldMeta(field, v3)
  const q: EditQuestion = {
    key: nextKey(),
    groupNo,
    questionType: 'CHOICE',
    stem: '',
    hint: '',
    profileField: field,
    matchRole: meta?.hardOnly ? 'HARD_FILTER' : (meta?.role ?? 'SOFT_WEIGHT'),
    options: [],
    min: undefined,
    max: undefined,
    unit: '',
    birth: false,
    followUp: '',
    followUpOptions: [],
    maxPick: undefined,
    exclusive: [],
    dynamic: false,
    showIfField: '',
    showIfCodes: [],
    showIfNotCodes: [],
  }
  resetForType(q, v3)
  return q
}

const trimOrUndef = (s: string) => (s.trim() ? s.trim() : undefined)

/** 一道题的题型参数；没有任何参数返回 undefined（库里存 null） */
function toConfig(q: EditQuestion): QuizQuestionConfig | undefined {
  const c: QuizQuestionConfig = {}
  if (q.questionType === 'NUMBER') Object.assign(c, { min: q.min, max: q.max, unit: trimOrUndef(q.unit), ...(q.birth && q.profileField === 'age' ? { input: 'BIRTH_YM' } : {}) })
  if (q.questionType === 'MATRIX') {
    if (q.followUp.trim()) c.followUp = q.followUp.trim()
    if (q.followUpOptions.length) c.followUpOptions = q.followUpOptions.map((o) => ({ code: o.code.trim(), label: o.label.trim() }))
  }
  if (q.questionType === 'MULTI') {
    if (q.maxPick != null) c.maxPick = q.maxPick
    if (q.exclusive.length) c.exclusive = [...q.exclusive]
    if (q.dynamic) c.dynamic = 'JOB_TAGS'
  }
  if (q.showIfField) {
    const s: QuizShowIf = { field: q.showIfField }
    if (q.showIfCodes.length) s.codes = [...q.showIfCodes]
    if (q.showIfNotCodes.length) s.notCodes = [...q.showIfNotCodes]
    c.showIf = s
  }
  return Object.keys(c).length ? c : undefined
}

export function toQuizQuestions(qs: EditQuestion[]): QuizQuestion[] {
  const v3 = isV3(qs)
  return qs.map((q, i) => {
    const meta = fieldMeta(q.profileField, v3)
    const config = toConfig(q)
    return {
      seq: i + 1,
      // 旧题库没有大题的概念，不传（后端按行号）
      ...(v3 ? { groupNo: q.groupNo } : {}),
      questionType: q.questionType,
      stem: q.stem.trim(),
      hint: trimOrUndef(q.hint),
      profileField: q.profileField,
      matchRole: q.matchRole,
      ...(config ? { config } : {}),
      options: noOptions(q.questionType)
        ? []
        : q.options.map((o) => {
            const out: QuizOption = { code: o.code.trim(), label: o.label.trim() }
            const sub = trimOrUndef(o.sub)
            if (sub) out.sub = sub
            // 工资题（新、旧）带到手区间；工资档同时带档位
            if (meta?.kind === 'range' || meta?.kind === 'salary') {
              if (o.min != null) out.min = o.min
              if (o.max != null) out.max = o.max
            }
            if (meta?.kind !== 'range') {
              const v = trimOrUndef(o.value)
              if (v) out.value = v
            }
            if (q.profileField === 'locked_region' && o.needRegion) out.needRegion = true
            return out
          }),
    }
  })
}

/**
 * 出现条件可以依赖的题：排在它前面的单选 / 判断 / 多选题。返回每道题能选的编码（多选的工种题带上全部工种）。
 */
export function showIfTargets(qs: EditQuestion[], index: number): { field: string; label: string; codes: ValueOption[] }[] {
  return qs
    .slice(0, index)
    .filter((q) => q.questionType === 'CHOICE' || q.questionType === 'JUDGE' || q.questionType === 'MULTI')
    .map((q) => ({ field: q.profileField, label: fieldLabel(q.profileField), codes: answerCodes(q) }))
}
/** 一道题的答案里可能出现的编码：库里的选项 + 动态工种 */
export function answerCodes(q: EditQuestion): ValueOption[] {
  const fixed = q.options.filter((o) => o.code.trim()).map((o) => ({ value: o.code.trim(), label: o.label.trim() || o.code.trim() }))
  if (!q.dynamic) return fixed
  const tags = dictOptions('JobType').filter((t) => !fixed.some((f) => f.value === t.value))
  return [...tags, ...fixed]
}

// ---------- 校验（与后端 QuizService.validate / ProfileBuilder.checkQuestion、checkOption 一致） ----------

export interface Issue {
  /** 题目下标；-1 = 整卷 */
  q: number
  msg: string
  /** 仅提示，不阻止保存 */
  warn?: boolean
}

export function validate(qs: EditQuestion[]): Issue[] {
  const v3 = isV3(qs)
  const issues: Issue[] = []
  if (v3) {
    if (qs.length < 1 || qs.length > MAX_ROWS) issues.push({ q: -1, msg: `小题为 1–${MAX_ROWS} 行（当前 ${qs.length} 行）` })
    const groups = new Set(qs.map((q) => q.groupNo))
    if (groups.size > MAX_GROUPS) issues.push({ q: -1, msg: `大题为 1–${MAX_GROUPS} 道（当前 ${groups.size} 道）` })
    const sorted = [...groups].sort((a, b) => a - b)
    if (sorted.some((g, i) => g !== i + 1)) issues.push({ q: -1, msg: `大题号最好从 1 开始连续编（当前是 ${sorted.join('、')}），求职者端按大题号显示「第几题」`, warn: true })
  } else if (qs.length < 1 || qs.length > MAX_QUESTIONS) {
    issues.push({ q: -1, msg: `题目为 1–${MAX_QUESTIONS} 道（当前 ${qs.length} 道）` })
  }
  const fields = new Set<string>()
  let softSeen = false
  let lastGroup = 0
  qs.forEach((q, i) => {
    const n = `Q${i + 1}`
    const meta = fieldsOf(v3).find((m) => m.field === q.profileField)
    if (!q.stem.trim()) issues.push({ q: i, msg: `${n} 题干不能为空` })
    else if (q.stem.trim().length > STEM_MAX) issues.push({ q: i, msg: `${n} 题干不超过 ${STEM_MAX} 字` })
    if (!meta) issues.push({ q: i, msg: `${n} 画像字段不能用在这套题里：${fieldLabel(q.profileField) || '未选择'}` })
    else if (fields.has(q.profileField)) issues.push({ q: i, msg: `${n} 画像字段重复：${meta.label}` })

    const hard = q.matchRole === 'HARD_FILTER'
    if (v3) {
      if (!Number.isInteger(q.groupNo) || q.groupNo < 1 || q.groupNo > 99) issues.push({ q: i, msg: `${n} 要填大题号` })
      else if (q.groupNo < lastGroup) issues.push({ q: i, msg: `${n} 同一大题的小题要排在一起，大题号从小到大` })
      lastGroup = Math.max(lastGroup, q.groupNo || 0)
      // 出现条件：依赖的题必须排在前面
      if (q.showIfField) {
        if (q.showIfField === q.profileField || !fields.has(q.showIfField)) issues.push({ q: i, msg: `${n} 出现条件依赖的题目必须排在它前面` })
        else {
          const target = qs.find((x) => x.profileField === q.showIfField)
          const codes = new Set(target ? answerCodes(target).map((c) => c.value) : [])
          const bad = [...q.showIfCodes, ...q.showIfNotCodes].filter((c) => !codes.has(c))
          if (bad.length) issues.push({ q: i, msg: `${n} 出现条件里的选项「${bad.join('、')}」在「${fieldLabel(q.showIfField)}」题里找不到，这道追问可能永远不出现`, warn: true })
          if (!q.showIfCodes.length && !q.showIfNotCodes.length) issues.push({ q: i, msg: `${n} 出现条件没有选任何选项，等于总是出现`, warn: true })
        }
      }
    } else {
      if (hard && softSeen) issues.push({ q: i, msg: `${n} 硬过滤题必须排在软打分题之前` })
      softSeen ||= !hard
      if (meta?.hardOnly && !hard) issues.push({ q: i, msg: `${n}「${meta.label}」应设为硬过滤`, warn: true })
    }
    fields.add(q.profileField)
    if (meta && !typesFor(q.profileField, v3).some((t) => t.value === q.questionType))
      issues.push({ q: i, msg: `${n}「${meta.label}」只能用${typesFor(q.profileField, v3).map((t) => t.label).join(' / ')}` })

    if (q.questionType === 'NUMBER') {
      const r = ageRange(v3)
      if (q.min == null || q.max == null) issues.push({ q: i, msg: `${n} 数字题要填最小值和最大值` })
      else if (q.min > q.max) issues.push({ q: i, msg: `${n} 最小值不能大于最大值` })
      else if (q.profileField === 'age' && (q.min < r.min || q.max > r.max)) issues.push({ q: i, msg: `${n} 年龄范围只能在 ${r.min}–${r.max} 岁之间` })
      if (q.unit.trim().length > 8) issues.push({ q: i, msg: `${n} 单位不超过 8 个字` })
      return
    }
    if (q.questionType === 'AREA') return

    if (q.questionType === 'MATRIX') {
      if (q.followUp.trim().length > FOLLOW_UP_MAX) issues.push({ q: i, msg: `${n} 追问不超过 ${FOLLOW_UP_MAX} 个字` })
      const vals = q.options.map((o) => o.value.trim())
      if (new Set(vals).size !== vals.length) issues.push({ q: i, msg: `${n} 矩阵题的行不能重复` })
      if (q.followUpOptions.length > FOLLOW_UP_OPTIONS_MAX) issues.push({ q: i, msg: `${n} 追问选项最多 ${FOLLOW_UP_OPTIONS_MAX} 个` })
      const fc = q.followUpOptions.map((o) => o.code.trim())
      if (q.followUpOptions.some((o) => !o.code.trim() || !o.label.trim()) || new Set(fc).size !== fc.length)
        issues.push({ q: i, msg: `${n} 追问选项的编码重复或缺少文字` })
      if (q.followUpOptions.length && !q.followUp.trim()) issues.push({ q: i, msg: `${n} 有追问选项但没写追问题干，求职者端不会追问`, warn: true })
      if (v3 && q.followUp.trim() && !q.followUpOptions.length) issues.push({ q: i, msg: `${n} 追问没有固定选项，求职者要自己打字；建议加上固定选项`, warn: true })
    }
    if (q.questionType === 'MULTI') {
      if (q.maxPick != null && (q.maxPick < 1 || q.maxPick > MAX_PICK_LIMIT)) issues.push({ q: i, msg: `${n} 最多可选个数须在 1–${MAX_PICK_LIMIT}` })
      const codes = new Set(q.options.map((o) => o.code.trim()))
      const bad = q.exclusive.filter((c) => !codes.has(c))
      if (bad.length) issues.push({ q: i, msg: `${n} 互斥选项「${bad.join('、')}」不在选项里` })
    }

    // 动态选项的多选题库里只存固定选项，1 个也可以
    const minOptions = q.questionType === 'MULTI' && q.dynamic ? 1 : MIN_OPTIONS
    if (q.options.length < minOptions || q.options.length > MAX_OPTIONS)
      issues.push({ q: i, msg: `${n} ${q.questionType === 'MATRIX' ? '行' : '选项'}为 ${minOptions}–${MAX_OPTIONS} 个（当前 ${q.options.length} 个）` })
    const codes = new Set<string>()
    const labels = new Set<string>()
    q.options.forEach((o, j) => {
      const on = `${n} ${q.questionType === 'MATRIX' ? '第' : '选项'} ${j + 1}${q.questionType === 'MATRIX' ? ' 行' : ''}`
      const code = o.code.trim()
      const label = o.label.trim()
      const value = o.value.trim()
      if (!code) issues.push({ q: i, msg: `${on} 缺少编码` })
      else if (codes.has(code)) issues.push({ q: i, msg: `${n} 选项编码重复：${code}` })
      codes.add(code)
      if (!label) issues.push({ q: i, msg: `${on} 缺少文字` })
      else if (labels.has(label)) issues.push({ q: i, msg: `${n} 选项文字重复：${label}` })
      labels.add(label)
      if (!meta) return
      const allowed = meta.values?.().map((v) => v.value) ?? []
      if (meta.kind === 'range') {
        if (o.min == null || o.max == null) issues.push({ q: i, msg: `${on} 薪资题需填写最低 / 最高金额`, warn: true })
        else if (o.min > o.max) issues.push({ q: i, msg: `${on} 最低金额不能大于最高金额` })
      } else if (meta.kind === 'salary') {
        if (!value) issues.push({ q: i, msg: `${on} 要选工资档` })
        else if (value !== SALARY_UNKNOWN) {
          if (o.min == null || o.max == null) issues.push({ q: i, msg: `${on} 工资档「${label || value}」要填到手区间的下限和上限` })
          else if (o.min > o.max) issues.push({ q: i, msg: `${on} 工资档的下限不能高于上限` })
          if (allowed.length && !allowed.includes(value)) issues.push({ q: i, msg: `${on} 工资档「${value}」不在字典里，企业侧会显示成「没做过 / 不确定」`, warn: true })
        }
      } else if (meta.kind === 'job') {
        if (code && allowed.length && !allowed.includes(code)) issues.push({ q: i, msg: `${on} 的编码「${code}」不是工种，也不是固定的「${meta.field === 'job_reject' ? '没有' : '都没做过'}」` })
      } else if (meta.kind === 'number') {
        if (!value) issues.push({ q: i, msg: `${on} 未填年限，按 0 年计`, warn: true })
        else if (!/^\d{1,2}$/.test(value)) issues.push({ q: i, msg: `${on} 年限需为 0–99 的整数` })
      } else if (!value) {
        // 题库 v3 的取值都必填（后端按取值解析）；旧题库只提示
        if (v3 || meta.kind === 'matrix') issues.push({ q: i, msg: `${on} 要选${meta.kind === 'matrix' ? '是哪一项' : '画像值'}` })
        else issues.push({ q: i, msg: `${on} 未填画像值，选择后不影响匹配`, warn: true })
      } else if (allowed.length && !allowed.includes(value)) {
        issues.push({ q: i, msg: `${on} 画像值「${o.value}」不可识别（会导致 C 端匹配失败）` })
      }
    })
    if (q.profileField === 'locked_region' && !q.options.some((o) => o.needRegion && o.value.trim() === 'LOCKED'))
      issues.push({ q: i, msg: `${n} 地域锁定题应有一个画像值为「锁定城市」且勾选「需选城市」的选项`, warn: true })
  })
  for (const f of v3 ? V3_REQUIRED : LEGACY_REQUIRED) {
    if (!fields.has(f)) issues.push({ q: -1, msg: `必须包含「${fieldLabel(f)}」题` })
  }
  return issues
}
