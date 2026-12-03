/**
 * 匹配引擎参数（P-13）：结构与后端 com.shitu.matching.domain.EngineConfig 一致。
 * 前端校验规则对齐 EngineAdminService.validated()，后端仍会再次校验（SYS_4000 + 中文提示）。
 *
 * D-65 打分规则 v2：软打分六项（工资 / 工种 / 通勤 / 班次体力 / 住宿 / 到岗）合计 100 分，再加减运营微调（±5 以内）；
 * 展示线以下不展示；求职者只看到三档匹配度。原来的岗位权重（挂岗衰减、诚信折扣等）不再参与排序，只有权重 ≤ 0 的岗位不进推荐。
 * 改版前的历史版本用的是旧字段名（distance / shift / dorm / experience，没有微调和三档分界）：按位置读成新字段，只读展示。
 */
export interface FactorWeights {
  salary: number
  jobType: number
  commute: number
  conditions: number
  living: number
  arrival: number
}
/** 运营微调：各项加减分之和夹在 ±maxTotal 之内 */
export interface Adjust {
  maxTotal: number
  lowQuotaMax: number
  lowQuotaBonus: number
  longPostDays: number
  longPostBonus: number
  highCreditMin: number
  highCreditBonus: number
  lowCreditBelow: number
  lowCreditPenalty: number
  creditBlockBelow: number
  noComplaintBonus: number
  complaintPenalty: number
  complaintBlockAt: number
}
/** 后端 EngineConfig.Adjust.DEFAULT（旧版本没有微调时用它） */
export const ADJUST_DEFAULT: Adjust = {
  maxTotal: 5,
  lowQuotaMax: 3,
  lowQuotaBonus: 2,
  longPostDays: 30,
  longPostBonus: 1,
  highCreditMin: 90,
  highCreditBonus: 1,
  lowCreditBelow: 60,
  lowCreditPenalty: 2,
  creditBlockBelow: 30,
  noComplaintBonus: 1,
  complaintPenalty: 1,
  complaintBlockAt: 3,
}
export interface DistanceTier {
  maxKm: number | null
  score: number
}
export interface DecayTier {
  maxDays: number | null
  factor: number
}
export interface CreditTier {
  minScore: number
  factor: number
}
export interface EngineConfig {
  factorWeights: FactorWeights
  distanceScore: DistanceTier[]
  decay: DecayTier[]
  lowConversion: { minPostedDays: number; maxConversionRate: number; factor: number } | null
  combineDecayAndConversion: 'MIN' | 'MULTIPLY'
  resetDecayOnHire: boolean
  credit: CreditTier[]
  penalty: { level2: number; level3: number } | null
  quota: { lowRemaining: number; factor: number } | null
  newJobBoost: { maxDays: number; factor: number } | null
  displayThreshold: number
  resultCount: number
  maxPerCompanyPublic: number
  /** 同一公司同一项目最多出现几个岗位（旧版本没有时按 2） */
  maxPerProject: number
  /** 三档匹配度分界：≥ levelHigh 较高，≥ levelMedium 中等，其余一般（旧版本没有时按 85 / 70） */
  levelHigh: number
  levelMedium: number
  adjust: Adjust
  /** 改版前的历史版本（旧字段名）：只用于页面提示，不提交 */
  legacy: boolean
}

/** 六项软打分：label 是页面上的名字，desc 说明这一项怎么给分（按原文第二部分第 3 节，分值指默认满分下的得分） */
export const FACTORS: { key: keyof FactorWeights; label: string; legacyLabel: string; desc: string }[] = [
  { key: 'salary', label: '工资', legacyLabel: '薪资（旧）', desc: '岗位月综合到手达到求职者的最低要求得满分；低 20% 以内按差距递减，低得更多不推荐；最低要求不确定的给一半分' },
  { key: 'jobType', label: '工种', legacyLabel: '工种（旧）', desc: '岗位工种他做过得六成，属于他没排除的工种再得四成；没做过的新手遇到新手友好或提供培训的岗位得满分' },
  { key: 'commute', label: '通勤', legacyLabel: '地域距离（旧）', desc: '在他能接受的通勤范围内得满分；愿意住宿舍且岗位有宿舍得八成；可外派的得约七成；略超出的按超出多少递减' },
  { key: 'conditions', label: '班次体力', legacyLabel: '班次（旧）', desc: '班次、站坐、加班、体力他都接受得满分；有选「看情况」的得约一半并给风险提示；有不接受的不得分' },
  { key: 'living', label: '住宿', legacyLabel: '住宿（旧）', desc: '打算住宿舍且岗位有宿舍得满分；住家且通勤合适得八成；租房或没想好、岗位有住宿条件得六成' },
  { key: 'arrival', label: '到岗', legacyLabel: '经验（旧）', desc: '随时能到岗遇上急招得满分；一周内得八成；一个月内、还不确定得六成' },
]
/** 运营微调的分值项（上限 5）和阈值项 */
export const ADJUST_BONUS: (keyof Adjust)[] = ['lowQuotaBonus', 'longPostBonus', 'highCreditBonus', 'lowCreditPenalty', 'noComplaintBonus', 'complaintPenalty']

/** 可选段落启用时的默认值（与种子 v1 一致） */
export const DEFAULTS = {
  lowConversion: { minPostedDays: 15, maxConversionRate: 0.1, factor: 0.5 },
  penalty: { level2: 0.5, level3: 0 },
  quota: { lowRemaining: 2, factor: 0.6 },
  newJobBoost: { maxDays: 3, factor: 1.15 },
}

const num = (v: unknown, d = 0): number => {
  const n = typeof v === 'number' ? v : typeof v === 'string' && v !== '' ? Number(v) : NaN
  return Number.isFinite(n) ? n : d
}
const numOrNull = (v: unknown): number | null => (v == null || v === '' ? null : num(v))
const obj = (v: unknown): Record<string, unknown> | null => (v && typeof v === 'object' && !Array.isArray(v) ? (v as Record<string, unknown>) : null)
const arr = (v: unknown): Record<string, unknown>[] => (Array.isArray(v) ? (v as Record<string, unknown>[]) : [])

/** 后端 JSON → 表单模型（BigDecimal 可能是数字或字符串，统一转 number） */
export function normalize(raw: Record<string, unknown>): EngineConfig {
  const fw = obj(raw.factorWeights) ?? {}
  const lc = obj(raw.lowConversion)
  const pe = obj(raw.penalty)
  const qu = obj(raw.quota)
  const nb = obj(raw.newJobBoost)
  const ad = obj(raw.adjust) ?? {}
  // 改版前的版本：六项权重用旧名字存，按位置读成新字段（后端 @JsonAlias 也是这么对应的）
  const legacy = !('commute' in fw) && ('distance' in fw || 'shift' in fw || 'dorm' in fw || 'experience' in fw)
  return {
    factorWeights: {
      salary: num(fw.salary),
      jobType: num(fw.jobType),
      commute: num(fw.commute ?? fw.distance),
      conditions: num(fw.conditions ?? fw.shift),
      living: num(fw.living ?? fw.dorm),
      arrival: num(fw.arrival ?? fw.experience),
    },
    distanceScore: arr(raw.distanceScore).map((t) => ({ maxKm: numOrNull(t.maxKm), score: num(t.score) })),
    decay: arr(raw.decay).map((t) => ({ maxDays: numOrNull(t.maxDays), factor: num(t.factor) })),
    lowConversion: lc ? { minPostedDays: num(lc.minPostedDays), maxConversionRate: num(lc.maxConversionRate), factor: num(lc.factor) } : null,
    combineDecayAndConversion: raw.combineDecayAndConversion === 'MULTIPLY' ? 'MULTIPLY' : 'MIN',
    resetDecayOnHire: raw.resetDecayOnHire === true,
    credit: arr(raw.credit).map((t) => ({ minScore: num(t.minScore), factor: num(t.factor) })),
    penalty: pe ? { level2: num(pe.level2), level3: num(pe.level3) } : null,
    quota: qu ? { lowRemaining: num(qu.lowRemaining), factor: num(qu.factor) } : null,
    newJobBoost: nb ? { maxDays: num(nb.maxDays), factor: num(nb.factor) } : null,
    displayThreshold: num(raw.displayThreshold),
    resultCount: num(raw.resultCount, 3),
    maxPerCompanyPublic: num(raw.maxPerCompanyPublic, 1),
    maxPerProject: num(raw.maxPerProject, 2),
    levelHigh: num(raw.levelHigh, 85),
    levelMedium: num(raw.levelMedium, 70),
    adjust: Object.fromEntries(Object.entries(ADJUST_DEFAULT).map(([k, d]) => [k, num(ad[k], d)])) as unknown as Adjust,
    legacy,
  }
}

/** 表单模型 → 提交体：分档最后一档强制为「以上」(null)，诚信分档按分数从高到低排序 */
export function toPayload(c: EngineConfig): Record<string, unknown> {
  const lastNull = <T extends Record<string, unknown>>(list: T[], key: keyof T) =>
    list.map((t, i) => ({ ...t, [key]: i === list.length - 1 ? null : t[key] }))
  // legacy 只是页面提示用的标记，不提交
  const { legacy: _legacy, ...rest } = c
  return {
    ...rest,
    factorWeights: { ...c.factorWeights },
    adjust: { ...c.adjust },
    // 距离分档已不再使用：旧配置里有就原样带回，页面不再编辑
    distanceScore: lastNull(c.distanceScore as unknown as Record<string, unknown>[], 'maxKm'),
    decay: lastNull(c.decay as unknown as Record<string, unknown>[], 'maxDays'),
    credit: [...c.credit].sort((a, b) => b.minScore - a.minScore).map((t) => ({ ...t })),
  }
}

export const weightSum = (w: FactorWeights) => FACTORS.reduce((a, f) => a + (Number(w[f.key]) || 0), 0)

function checkTiers(name: string, maxes: (number | null)[], out: string[]) {
  if (maxes.length === 0) {
    out.push(`${name}至少一档`)
    return
  }
  let prev: number | null = null
  for (let i = 0; i < maxes.length - 1; i++) {
    const m = maxes[i]
    if (m == null || !(m > 0)) {
      out.push(`${name}第 ${i + 1} 档必须填写大于 0 的上限（只有最后一档可以留空）`)
      return
    }
    if (prev != null && m <= prev) {
      out.push(`${name}的上限必须从小到大`)
      return
    }
    prev = m
  }
}
const inRange = (v: number | null | undefined, min: number, max: number) => v != null && Number.isFinite(v) && v >= min && v <= max

/** 本地校验（与后端一致），返回中文错误列表 */
export function validate(c: EngineConfig): string[] {
  const out: string[] = []
  const sum = weightSum(c.factorWeights)
  if (sum !== 100) out.push(`六项打分满分之和必须等于 100（当前 ${sum}）`)
  if (FACTORS.some((f) => !(c.factorWeights[f.key] >= 0))) out.push('六项打分的满分不能为负数')
  if (!inRange(c.maxPerProject, 1, 20)) out.push('每个项目最多几个须在 1–20')
  if (!(c.levelMedium >= 0 && c.levelMedium < c.levelHigh && c.levelHigh <= 100)) out.push('匹配度分界须满足 0 ≤ 中等 < 较高 ≤ 100')
  const a = c.adjust
  if (!inRange(a.maxTotal, 0, 5)) out.push('运营微调总分上限须在 0–5（不得压过求职者自己的偏好分）')
  if (ADJUST_BONUS.some((k) => !(a[k] >= 0))) out.push('运营微调的各项分值不能为负数')
  else if (ADJUST_BONUS.some((k) => a[k] > 5)) out.push('运营微调的单项分值不超过 5')
  if (!(a.lowQuotaMax >= 0 && a.longPostDays >= 0)) out.push('名额、挂岗天数阈值不能为负数')
  if (!(a.creditBlockBelow >= 0 && a.creditBlockBelow <= a.lowCreditBelow && a.lowCreditBelow <= a.highCreditMin && a.highCreditMin <= 100))
    out.push('诚信分阈值须满足 0 ≤ 不进推荐 ≤ 扣分 ≤ 加分 ≤ 100')
  if (!(a.complaintBlockAt >= 1)) out.push('投诉不进推荐的次数至少为 1')
  checkTiers('挂岗衰减', c.decay.map((t) => t.maxDays), out)
  if (c.decay.some((t) => !inRange(t.factor, 0, 1))) out.push('衰减系数须在 0–1')
  if (c.credit.length === 0) out.push('诚信分档至少一档')
  if (c.credit.some((t) => !inRange(t.minScore, 0, 100))) out.push('诚信分档的分数须在 0–100')
  if (c.credit.some((t) => !inRange(t.factor, 0, 2))) out.push('诚信系数须在 0–2')
  if (c.credit.length > 0 && !c.credit.some((t) => t.minScore === 0)) out.push('诚信分档必须包含 0 分档（兜底）')
  if (new Set(c.credit.map((t) => t.minScore)).size !== c.credit.length) out.push('诚信分档的分数不能重复')
  if (c.lowConversion) {
    if (!inRange(c.lowConversion.factor, 0, 1)) out.push('低转化系数须在 0–1')
    if (!inRange(c.lowConversion.maxConversionRate, 0, 1)) out.push('低转化阈值须在 0–1')
  }
  if (c.penalty) {
    if (!inRange(c.penalty.level2, 0, 1)) out.push('二级处罚系数须在 0–1')
    if (!inRange(c.penalty.level3, 0, 1)) out.push('三级处罚系数须在 0–1')
  }
  if (c.quota && !inRange(c.quota.factor, 0, 1)) out.push('名额将满系数须在 0–1')
  if (c.newJobBoost && !inRange(c.newJobBoost.factor, 0, 2)) out.push('新岗加权须在 0–2')
  if (!inRange(c.displayThreshold, 0, 100)) out.push('展示线须在 0–100')
  if (!inRange(c.resultCount, 1, 20)) out.push('结果条数须在 1–20')
  if (!inRange(c.maxPerCompanyPublic, 1, c.resultCount)) out.push('同公司上限须在 1 到结果条数之间')
  return out
}

// ---------------------------------------------------------------- 与生效版本的差异（只读）

const SECTION: Record<string, string> = {
  factorWeights: '六项打分满分',
  adjust: '运营微调',
  maxPerProject: '每个项目最多几个',
  levelHigh: '匹配度较高（≥）',
  levelMedium: '匹配度中等（≥）',
  distanceScore: '距离分档（已不用）',
  decay: '挂岗衰减',
  lowConversion: '低转化降权',
  combineDecayAndConversion: '衰减与低转化合并方式',
  resetDecayOnHire: '入职后重置衰减',
  credit: '诚信分档',
  penalty: '处罚系数',
  quota: '名额将满',
  newJobBoost: '新岗加权',
  displayThreshold: '展示线',
  resultCount: '结果条数',
  maxPerCompanyPublic: '同公司上限（公域）',
}
const FIELD: Record<string, string> = {
  ...Object.fromEntries(FACTORS.map((f) => [f.key, f.label])),
  maxKm: '上限 km',
  score: '得分',
  maxDays: '上限天数',
  factor: '系数',
  minScore: '最低分',
  minPostedDays: '最少挂岗天数',
  maxConversionRate: '转化率阈值',
  level2: '二级',
  level3: '三级',
  lowRemaining: '剩余名额 ≤',
  maxTotal: '总分上限（±）',
  lowQuotaMax: '急招：剩余名额不超过',
  lowQuotaBonus: '急招加分',
  longPostDays: '长挂：挂岗超过（天）',
  longPostBonus: '长挂加分',
  highCreditMin: '诚信加分线（≥）',
  highCreditBonus: '诚信加分',
  lowCreditBelow: '诚信扣分线（<）',
  lowCreditPenalty: '诚信扣分',
  creditBlockBelow: '诚信分低于此不进推荐',
  noComplaintBonus: '无投诉加分',
  complaintPenalty: '有投诉扣分',
  complaintBlockAt: '投诉达到此次数不进推荐',
}

function flatten(v: unknown, path: string, out: Map<string, string>) {
  if (Array.isArray(v)) {
    if (v.length === 0) out.set(path, '[]')
    v.forEach((x, i) => flatten(x, `${path}[${i}]`, out))
  } else if (v && typeof v === 'object') {
    for (const [k, x] of Object.entries(v)) flatten(x, path ? `${path}.${k}` : k, out)
  } else {
    out.set(path, v == null ? '—' : String(v))
  }
}

export function pathLabel(path: string): string {
  const m = /^([a-zA-Z]+)(?:\[(\d+)])?(?:\.([a-zA-Z0-9]+))?$/.exec(path)
  if (!m) return path
  const [, sec, idx, field] = m
  let s = SECTION[sec] ?? sec
  if (idx != null) s += ` 第 ${Number(idx) + 1} 档`
  if (field) s += ` · ${FIELD[field] ?? field}`
  return s
}

export interface DiffRow {
  path: string
  label: string
  before: string
  after: string
}
/** 比较两份配置（都先 normalize + toPayload，避免数字 / 字符串差异） */
export function diff(base: EngineConfig, next: EngineConfig): DiffRow[] {
  const a = new Map<string, string>()
  const b = new Map<string, string>()
  flatten(toPayload(base), '', a)
  flatten(toPayload(next), '', b)
  const keys = [...new Set([...a.keys(), ...b.keys()])]
  return keys
    .filter((k) => a.get(k) !== b.get(k))
    .map((k) => ({ path: k, label: pathLabel(k), before: a.get(k) ?? '（无）', after: b.get(k) ?? '（无）' }))
}
