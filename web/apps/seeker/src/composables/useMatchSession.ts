import { computed, watch } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { GUEST, useMatchStore } from '@/stores/match'

/**
 * 问薪相关页面公用：把问薪暂存绑定到当前用户（游客绑定到 guest，D-62 先答题后登录）；
 * 给出锁定态（R-03：报名后面试结果出来前不能重新找工作）。
 */
export function useMatchSession() {
  const auth = useAuthStore()
  const match = useMatchStore()

  watch(
    () => (auth.isLoggedIn ? auth.profile?.userId : GUEST),
    (id) => {
      if (id) match.bind(id)
    },
    { immediate: true },
  )

  const profile = computed(() => auth.profile)
  const locked = computed(() => !!profile.value && !profile.value.canStartMatching)
  /** 报名后的锁定（待面试 / 待确权） */
  const appliedLock = computed(() => profile.value?.status === 'PENDING_INTERVIEW' || profile.value?.status === 'PENDING_CONFIRM')
  const lockText = computed(() => {
    if (profile.value?.status === 'PENDING_CONFIRM') return '你已通过面试，办理入职期间不能重新找工作'
    if (appliedLock.value) return '你已报名岗位，面试结果出来前不能重新找工作'
    if (profile.value?.status === 'EMPLOYED') return '你已入职在岗，当前不能找工作'
    return '当前状态暂不能找工作'
  })

  const isGuest = computed(() => !auth.isLoggedIn)

  return { auth, match, profile, locked, appliedLock, lockText, isGuest }
}
