import { useRouter } from 'vue-router'
import { useMatchStore } from '@/stores/match'
import { groupIndexOf, groupQuestions } from '@/utils/quiz'

/**
 * 从结果页 / 预览页回到答题页修改答案（D-65）：已答的内容都留着，直接落到要改的那道大题。
 * field 传画像字段（如 salary_floor 工资底线、commute 通勤）；不传就从第 1 题开始逐题确认。
 */
export function useQuizEdit() {
  const router = useRouter()
  const match = useMatchStore()

  async function editAnswers(field?: string, replace = false) {
    let step = 0
    if (field) {
      try {
        step = groupIndexOf(groupQuestions((await match.loadQuiz()).questions), field)
      } catch {
        step = 0 // 题库没取到：答题页自己会提示并重试
      }
    }
    match.setStep(step)
    // 指定了要改哪一条：答题页只改这一道，改完直接重新匹配（D-78「放宽要求」）
    const to = field ? '/match/quiz?relax=1' : '/match/quiz'
    await (replace ? router.replace(to) : router.push(to))
  }

  return { editAnswers }
}
