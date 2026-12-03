import type { JobFacts } from '@shitu/api-client'

/** 字典取中文名（useDict().label） */
type LabelFn = (dict: string, value: string | null | undefined) => string

/**
 * 发薪方式标签（D-65）：日结 / 周结要大而显眼，月结等只当普通标签。
 * strong = true 的放在工资下面的醒目位置。
 */
export function payTag(f: JobFacts | undefined, label: LabelFn): { text: string; strong: boolean } | null {
  if (!f?.payFrequency) return null
  const strong = f.payFrequency === 'DAILY' || f.payFrequency === 'WEEKLY'
  const name = label('PayFrequency', f.payFrequency)
  return { text: strong ? name : `发薪：${name}`, strong }
}

/**
 * 岗位事实标签（D-65）：班次、站 / 坐、体力、加班、住宿、餐饮、发薪方式（非日结 / 周结）、新手友好、提供培训。
 * 文字全部取字典，只陈述岗位填的事实，不拼金额，也不拼「包…」这类承诺性的说法。
 * detail = false（推荐结果卡片）：整改意见规定结果页不出现补贴类字眼，所以「有租房补助」只写「不提供宿舍」、
 * 「有餐费补助」不写；这些在岗位详情页（detail = true）照实显示。
 */
export function factChips(f: JobFacts | undefined, label: LabelFn, detail = false): string[] {
  if (!f) return []
  const out: string[] = []
  if (f.shiftType) out.push(label('ShiftType', f.shiftType))
  if (f.standType) out.push(label('StandType', f.standType))
  if (f.physicalLevel) out.push(label('PhysicalLevel', f.physicalLevel))
  if (f.overtimeReq) out.push(label('OvertimeReq', f.overtimeReq))
  if (f.dormType) out.push(label('DormType', !detail && f.dormType === 'SUBSIDY' ? 'NONE' : f.dormType))
  if (f.mealType && (detail || f.mealType !== 'MEAL_SUBSIDY')) out.push(label('MealType', f.mealType))
  const pay = payTag(f, label)
  if (pay && !pay.strong) out.push(pay.text)
  if (f.newbieFriendly) out.push('新手友好')
  if (f.trainingProvided) out.push('提供培训')
  return out.filter(Boolean)
}

/** 宿舍的具体情况（只在岗位提供宿舍时有）：几人间、空调、独立卫浴 */
export function dormDetails(j: { dormProvided: boolean; dormRoomSize?: number; dormAircon?: boolean; dormPrivateBath?: boolean }): string[] {
  if (!j.dormProvided) return []
  const out: string[] = []
  if (j.dormRoomSize) out.push(`${j.dormRoomSize} 人间`)
  if (j.dormAircon) out.push('有空调')
  if (j.dormPrivateBath) out.push('独立卫浴')
  return out
}
