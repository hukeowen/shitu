import { createRouter, createWebHistory, type RouteComponent, type RouteRecordRaw } from 'vue-router'
import { ElMessage } from 'element-plus'
import { refreshSession } from '@shitu/api-client'
import AppLayout from '@/layout/AppLayout.vue'
import { useAuthStore } from '@/stores/auth'
import { useMeStore } from '@/stores/me'
import { canAccess, homePath } from './access'
import { APP_TITLE, MENU } from './menu'

type Lazy = () => Promise<RouteComponent>

/** 已实现的页面（Sprint 1 / 3 / 4 / 5）；其余菜单项仍为占位页 */
const VIEWS: Record<string, Lazy> = {
  '/pm/jobs': () => import('@/views/jobs/JobListView.vue'),
  '/pm/jobs/edit': () => import('@/views/jobs/JobEditView.vue'),
  '/settings/org': () => import('@/views/settings/OrgView.vue'),
  '/settings/projects': () => import('@/views/settings/ProjectsView.vue'),
  '/settings/channels': () => import('@/views/settings/ChannelsView.vue'),
  '/site/home': () => import('@/views/site/SiteHomeView.vue'),
  '/site/todo': () => import('@/views/site/SiteTodoView.vue'),
  '/site/follow': () => import('@/views/site/SiteFollowView.vue'),
  '/site/onboard': () => import('@/views/site/SiteOnboardView.vue'),
  // A-06 / A-07 合并进流转池的工单抽屉：菜单保留，打开后默认定位到对应页签
  '/broker/pool': () => import('@/views/broker/BrokerPoolView.vue'),
  '/broker/report': () => import('@/views/broker/BrokerPoolView.vue'),
  '/broker/rematch': () => import('@/views/broker/BrokerPoolView.vue'),
  '/pm/staff': () => import('@/views/pm/StaffView.vue'),
  '/pm/resign': () => import('@/views/pm/ResignView.vue'),
  '/pm/duty': () => import('@/views/pm/DutyView.vue'),
  '/pm/roster': () => import('@/views/pm/RosterView.vue'),
  '/owner/bills': () => import('@/views/owner/BillsView.vue'),
  '/circulation/ledger': () => import('@/views/owner/LedgerView.vue'),
  '/circulation/people': () => import('@/views/owner/CirculationPeopleView.vue'),
  // Sprint 5
  '/pm/board': () => import('@/views/pm/BoardView.vue'),
  '/pm/kb': () => import('@/views/pm/KbView.vue'),
  '/pm/advance': () => import('@/views/pm/AdvanceView.vue'),
  '/pm/incidents': () => import('@/views/pm/IncidentsView.vue'),
  '/payroll/batches': () => import('@/views/payroll/PayrollImportView.vue'),
  '/payroll/appeals': () => import('@/views/payroll/PayslipAppealsView.vue'),
  '/payroll/recon': () => import('@/views/payroll/AdvanceReconView.vue'),
  '/owner/overview': () => import('@/views/owner/OverviewView.vue'),
  '/owner/channel-report': () => import('@/views/owner/ChannelReportView.vue'),
}

const children: RouteRecordRaw[] = MENU.flatMap((g) =>
  g.items.map((it) => ({
    path: it.path,
    component: VIEWS[it.path] ?? (() => import('@/views/PlaceholderView.vue')),
    meta: { title: it.title, proto: it.proto, group: g.title, access: it.access },
  })),
)

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    { path: '/login', component: () => import('@/views/LoginView.vue'), meta: { title: '登录', public: true } },
    {
      path: '/onboarding/apply',
      component: () => import('@/views/onboarding/OnboardingApplyView.vue'),
      meta: { title: '入驻申请', public: true },
    },
    {
      path: '/onboarding/status',
      component: () => import('@/views/onboarding/OnboardingStatusView.vue'),
      meta: { title: '入驻进度' },
    },
    {
      path: '/',
      component: AppLayout,
      // 未知地址：在后台框架内显示「页面不存在」，不再悄悄跳回首页
      children: [
        ...children,
        // 站内信 / 短信里的取消申请链接与驻场手机端共用 /cancel-requests：后台落到待办清单的「取消申请」页签
        { path: 'cancel-requests', redirect: { path: '/site/todo', query: { tab: 'cancel' } } },
        { path: ':pathMatch(.*)*', component: () => import('@/views/NotFoundView.vue'), meta: { title: '页面不存在', notFound: true } },
      ],
    },
  ],
})

/** 页面刷新后内存 token 丢失：首次导航用 refresh Cookie 恢复一次 */
let restored = false

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  const meStore = useMeStore()

  if (!auth.accessToken && !restored) {
    restored = true
    await refreshSession()
  }
  restored = true

  if (to.meta.public) {
    // 已登录再访问登录页 → 回首页
    if (to.path === '/login' && auth.accessToken) {
      if (!meStore.me) await meStore.load().catch(() => undefined)
      if (meStore.me) return meStore.me.operational ? homePath(meStore.me) : '/onboarding/status'
    }
    return true
  }

  if (!auth.accessToken) {
    meStore.clear()
    return { path: '/login', query: to.fullPath !== '/' ? { redirect: to.fullPath } : undefined }
  }

  if (!meStore.me) {
    try {
      await meStore.load()
    } catch {
      auth.accessToken = null
      return '/login'
    }
  }
  const me = meStore.me
  if (!me) return '/login'

  if (!me.operational) return to.path === '/onboarding/status' ? true : '/onboarding/status'
  if (to.path === '/onboarding/status' || to.path === '/') return homePath(me)
  // 页面存在但当前角色无权访问：仍回到该角色的首页，并给出提示
  if (!canAccess(me, to.meta.access)) {
    ElMessage.warning('没有访问该页面的权限')
    return homePath(me)
  }
  return true
})

router.afterEach((to) => {
  document.title = to.meta.title ? `${to.meta.title} · ${APP_TITLE}` : APP_TITLE
})

export default router
