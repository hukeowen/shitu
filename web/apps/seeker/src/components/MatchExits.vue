<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { showConfirmDialog, showDialog, showToast } from 'vant'
import { errorMessage, seekerApi } from '@shitu/api-client'
import { IconChevronRight } from '@shitu/ui-icons'
import { useQuizEdit } from '@/composables/useQuizEdit'
import { useAuthStore } from '@/stores/auth'
import { useMatchStore } from '@/stores/match'
import { answerTexts, isVisible } from '@/utils/quiz'

/**
 * 匹配结果页的出口（D-78 / D-79）：没有合适的岗位，或者对推荐的都不满意时给三条路，不设「重新答题」。
 * ① 放宽条件再匹配：选一条要放宽的，只改那一道题，改完直接重新匹配；后端说得出「先放宽哪条最有用」时标出来。
 * ② 招聘老师 1 对 1 帮我找：把求职要求交给平台的招聘老师人工找（要登录；专属服务已经有专属顾问在跟，不重复给）。
 *    只说「帮你找」，不承诺一定入职。交上去的内容里不带最低工资要求。
 * ③ 职业规划师建议：想学技术、想往上走的，像聊天一样说说现状和想法。
 */
const props = withDefaults(
  defineProps<{
    replace?: boolean
    primary?: boolean
    /** 后端建议先放宽的那道题（画像字段名） */
    relaxField?: string | null
    /** 已经有专属顾问在人工跟进（专属服务）：不再给「招聘老师帮我找」 */
    hideHuman?: boolean
  }>(),
  { replace: false, primary: true, relaxField: null, hideHuman: false },
)
const emit = defineEmits<{ login: [] }>()
const router = useRouter()
const auth = useAuthStore()
const match = useMatchStore()
const { editAnswers } = useQuizEdit()

const RELAX = [
  { name: '上班路程放远一点', subname: '或者改成可以住宿舍', field: 'commute' },
  { name: '工作条件放宽一点', subname: '两班倒、站班、加班这些', field: 'work_conditions' },
  { name: '不想做的工作少勾几个', subname: '', field: 'job_reject' },
  { name: '工资要求降一档', subname: '最低到手工资往下调一档', field: 'salary_floor' },
]
/** 建议先放宽的那条排第一并标出来 */
const actions = computed(() => {
  const hit = RELAX.find((r) => r.field === props.relaxField)
  if (!hit) return RELAX
  return [{ ...hit, subname: '建议先改这条，改了就能看到岗位', color: 'var(--primary-text)' }, ...RELAX.filter((r) => r !== hit)]
})
const show = ref(false)
function onPick(item: { field: string }) {
  show.value = false
  void editAnswers(item.field, props.replace)
}

/** 交给招聘老师的求职要求：照他答的写，最低工资要求不写（只用于匹配，不给任何人看金额） */
function requirement(): string {
  const qz = match.quiz
  if (!qz) return ''
  return qz.questions
    .filter((q) => q.profileField !== 'salary_floor' && isVisible(q, qz.questions, match.answers))
    .flatMap((q) => answerTexts(q, match.answers[q.seq]))
    .join('；')
}
const asking = ref(false)
const asked = ref(false)
async function askHuman() {
  if (asking.value) return
  if (!auth.isLoggedIn) {
    try {
      await showConfirmDialog({ title: '先登录', message: '招聘老师要用你的手机号联系你，登录后再点一次就行。', confirmButtonText: '去登录', cancelButtonText: '先不用' })
    } catch {
      return
    }
    emit('login')
    return
  }
  if (asked.value) {
    showToast('已经交给招聘老师了，请保持手机畅通')
    return
  }
  try {
    await showConfirmDialog({
      title: '让招聘老师帮我找',
      message: '会把你刚才答的求职要求交给招聘老师，用你登录的手机号联系你，1 对 1 帮你找。能不能入职，以企业面试结果为准。',
      confirmButtonText: '好的',
      cancelButtonText: '先不用',
    })
  } catch {
    return
  }
  asking.value = true
  try {
    await seekerApi.submitFeedback({ category: 'OTHER', content: `【人工找工作】推荐的岗位不满意或没有合适的，想让招聘老师帮忙找。\n求职要求：${requirement() || '未留存，请电话了解'}`.slice(0, 500) })
    asked.value = true
    await showDialog({ title: '已交给招聘老师', message: '请保持手机畅通，招聘老师会尽快联系你。回复也会出现在底部的「消息」里。' })
  } catch (e) {
    showToast(errorMessage(e, '没交上去，请稍后再试'))
  } finally {
    asking.value = false
  }
}
</script>

<template>
  <div class="exits" data-testid="match-exits">
    <van-button :type="primary ? 'primary' : 'default'" size="large" block data-testid="exit-relax" @click="show = true">放宽条件再匹配</van-button>
    <van-button v-if="!hideHuman" size="large" block data-testid="exit-human" :loading="asking" @click="askHuman">招聘老师 1 对 1 帮我找</van-button>
    <button type="button" class="link career" data-testid="exit-career" @click="router.push('/career')">想学技术、往上走？听听职业规划师建议<IconChevronRight :size="16" /></button>
    <van-action-sheet
      v-model:show="show"
      :actions="actions"
      title="想放宽哪一条？"
      description="只改这一条，其他答过的不用重填"
      cancel-text="先不改"
      teleport="body"
      @select="onPick"
    />
  </div>
</template>

<style scoped>
.exits { display: grid; gap: var(--space-3); }
.career { display: flex; align-items: center; justify-content: center; min-height: 44px; font-size: var(--font-size-body); }
</style>
