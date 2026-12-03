import { dictLabel, type DormType, type JobView } from '@shitu/api-client'

/**
 * 岗位结构化标签（D-65）在公司后台的共用逻辑：缺哪些标签、详情 / 列表上怎么摆。
 * 中文名一律取字典，这里不写枚举的中文。
 */

/** 年龄要求的合法范围、工种标签上限（与后端 JobService 一致） */
export const AGE_MIN = 18
export const AGE_MAX = 60
export const MAX_JOB_TAGS = 5

/** 有宿舍（收费或不收费）；补助、待确认、不提供都不算（与后端 JobService.hasDorm 一致） */
export function hasDorm(t: DormType | null | undefined): boolean {
  return t === 'PROVIDED_FREE' || t === 'PROVIDED_PAID'
}

type TagJob = Pick<
  JobView,
  | 'jobTags'
  | 'jobType'
  | 'payFrequency'
  | 'salaryStructure'
  | 'shiftType'
  | 'standType'
  | 'physicalLevel'
  | 'overtimeReq'
  | 'dormType'
  | 'mealType'
  | 'latestArrival'
  | 'newbieFriendly'
  | 'trainingProvided'
>

/** 岗位还缺哪些必填标签：prop 是编辑表单的字段名，name 是表单上的标签文字（按表单顺序） */
export function missingTagFields(j: TagJob): { prop: string; name: string }[] {
  const m: { prop: string; name: string }[] = []
  if (!j.jobTags?.length && !j.jobType) m.push({ prop: 'jobTags', name: '工种' })
  if (!j.payFrequency) m.push({ prop: 'payFrequency', name: '发薪方式' })
  if (!j.salaryStructure?.length) m.push({ prop: 'salaryStructure', name: '薪资构成' })
  if (!j.shiftType) m.push({ prop: 'shiftType', name: '班次' })
  if (!j.standType) m.push({ prop: 'standType', name: '站坐类型' })
  if (!j.physicalLevel) m.push({ prop: 'physicalLevel', name: '体力强度' })
  if (!j.overtimeReq) m.push({ prop: 'overtimeReq', name: '加班要求' })
  if (!j.dormType) m.push({ prop: 'dormType', name: '住宿条件' })
  if (!j.mealType) m.push({ prop: 'mealType', name: '餐饮条件' })
  if (!j.latestArrival) m.push({ prop: 'latestArrival', name: '最晚到岗要求' })
  if (j.newbieFriendly == null) m.push({ prop: 'newbieFriendly', name: '是否新手友好' })
  if (j.trainingProvided == null) m.push({ prop: 'trainingProvided', name: '是否提供培训' })
  return m
}

/** 列表上要不要挂「标签待补全」：后端判定不齐，或薪资构成还是空的（旧岗位迁移后为空） */
export function tagsPending(j: TagJob & Pick<JobView, 'tagsComplete'>): boolean {
  return j.tagsComplete === false || missingTagFields(j).length > 0
}

/** 工种标签（旧数据没有 jobTags 时退回主工种） */
export function jobTagList(j: Pick<JobView, 'jobTags' | 'jobType'>): string[] {
  return j.jobTags?.length ? j.jobTags : j.jobType ? [j.jobType] : []
}

/** 工种中文名，用「、」连接 */
export function jobTagsText(j: Pick<JobView, 'jobTags' | 'jobType'>): string {
  return jobTagList(j)
    .map((t) => dictLabel('JobType', t))
    .join('、')
}

/** 薪资构成中文名，用「、」连接；没填返回空串 */
export function salaryStructureText(j: Pick<JobView, 'salaryStructure'>): string {
  return (j.salaryStructure ?? []).map((s) => dictLabel('SalaryPart', s)).join('、')
}

/** 住宿一句话：住宿条件 + 有宿舍时的房型、设施 */
export function dormText(j: Pick<JobView, 'dormType' | 'dormProvided' | 'dormRoomSize' | 'dormAircon' | 'dormPrivateBath'>): string {
  if (!j.dormType) return ''
  const parts = [dictLabel('DormType', j.dormType)]
  if (hasDorm(j.dormType)) {
    if (j.dormRoomSize) parts.push(`${j.dormRoomSize} 人间`)
    if (j.dormAircon) parts.push('空调')
    if (j.dormPrivateBath) parts.push('独立卫浴')
  }
  return parts.join(' · ')
}
