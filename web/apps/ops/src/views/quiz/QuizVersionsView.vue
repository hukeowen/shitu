<script setup lang="ts">
import { computed, onMounted, ref, shallowRef } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { dictLabel, errorMessage, opsApi, type QuizFunnel, type QuizView } from '@shitu/api-client'
import { IconChartColumn, IconClipboardList, IconInbox, IconListFilter, IconPlus, IconTriangleExclamationPoint } from '@shitu/ui-icons'
import { confirmInBox, isNetwork } from '@/composables/boxSubmit'
import { QUIZ_PUBLISH_ROLES } from '@/router/menu'
import { useAuthStore } from '@/stores/auth'
import { actionsColWidth } from '@/utils/actionsWidth'
import { fmtDateTime } from '@/utils/format'
import { MAX_GROUPS, MAX_ROWS, QUESTION_TYPES, QUIZ_STATUS, fieldLabel, groupCount } from './quizMeta'

/** P-12 AI 问薪题库：版本列表、新建草稿（复制生效版本）、发布 / 回滚（仅超管） */
const router = useRouter()
const auth = useAuthStore()
const canPublish = computed(() => auth.hasAnyRole(QUIZ_PUBLISH_ROLES))

const rows = shallowRef<QuizView[]>([])
const loaded = ref(false)
const loading = ref(false)
const error = ref('')
const offline = ref(false)
const creating = ref(false)
/** 发布 / 回滚被后端拒绝的版本：只置灰这一条的那个操作，原因留在表格上方 */
const blocked = ref<Record<number, string>>({})

async function load() {
  loading.value = true
  error.value = ''
  offline.value = false
  try {
    rows.value = await opsApi.quizVersions()
    loaded.value = true
    blocked.value = {}
  } catch (e) {
    error.value = errorMessage(e, '加载失败，请稍后重试')
    offline.value = isNetwork(e)
    rows.value = []
    loaded.value = false
  } finally {
    loading.value = false
  }
}
onMounted(load)

// 前端分页：接口一次返回全部版本
const page = ref(1)
const pageSize = ref(10)
const paged = computed(() => rows.value.slice((page.value - 1) * pageSize.value, page.value * pageSize.value))

/**
 * 答题漏斗：打开答题页 → 提交答案 → 匹配到岗位 → 报名，四步都是按人去重的人数。和版本列表是两个独立区块，各自加载、各自重新加载。
 * 「打开答题页」来自单独的打开记录，后三步来自匹配会话，两者不是同一批人的逐级筛选：
 * 打开记录不完整时会出现「提交人数 > 打开人数」，此时不计算转化率，并明确提示原因。
 */
const DISMISS_TEXT: Record<string, string> = { SALARY_LOW: '工资低', TOO_FAR: '太远', JOB_TYPE: '不想干这个活', SHIFT: '班次 / 加班不合适', PHYSICAL: '太累', DORM: '住的不合适', ARRIVAL: '到岗时间赶不上', OTHER: '其他' }
const funnelDays = ref(7)
const funnel = ref<QuizFunnel | null>(null)
const funnelLoading = ref(false)
const funnelError = ref('')
const funnelOffline = ref(false)
async function loadFunnel() {
  funnelLoading.value = true
  funnelError.value = ''
  funnelOffline.value = false
  // 切换时间范围：加载中不显示上一个范围的数字
  funnel.value = null
  try {
    funnel.value = await opsApi.quizFunnel(funnelDays.value)
  } catch (e) {
    funnelError.value = errorMessage(e, '漏斗数据加载失败')
    funnelOffline.value = isNetwork(e)
  } finally {
    funnelLoading.value = false
  }
}
onMounted(loadFunnel)
/** 整改意见的两项问卷指标：默认策略使用率（目标 ≤ 35%）、一致性校验触发率（目标 ≤ 10%） */
const quality = computed(() => {
  const f = funnel.value
  if (!f || f.sessions == null) return null
  const pct = (a: number, b: number) => (b > 0 ? Math.round((a / b) * 100) : null)
  const d = pct(f.sessionsDefault ?? 0, f.sessions)
  const c = pct(f.sessionsInconsistent ?? 0, f.sessionsChecked ?? 0)
  return {
    sessions: f.sessions,
    items: [
      { key: 'default', label: '用了默认策略', hint: '有题选了「不确定 / 都可以」，系统按默认值推荐', n: f.sessionsDefault ?? 0, of: f.sessions, pct: d, target: 35, hot: d != null && f.sessions >= 10 && d > 35 },
      { key: 'check', label: '答案对不上被提示', hint: '工资底线比上一份高两档以上（旧题库还包括选了 30 分钟内通勤又住宿舍）', n: f.sessionsInconsistent ?? 0, of: f.sessionsChecked ?? 0, pct: c, target: 10, hot: c != null && (f.sessionsChecked ?? 0) >= 10 && c > 10 },
    ],
  }
})
/** D-79 没匹配到岗位的原因：缺岗位该去招商，规则严该调参数，条件卡得多该改题 */
const CAUSE_HINT: Record<string, string> = {
  SUPPLY_SHORT: '范围内没有在招岗位，或在招的都招满 / 公司异常 / 岗位标签没填全 → 该补岗位',
  NO_JOB_IN_AREA: '把通勤、外地放开就有岗位 → 他所在的地方缺岗位',
  SALARY_FLOOR_HIGH: '把工资底线放开就有岗位 → 岗位工资够不着他的要求',
  HARD_FILTER: '工作条件、不想做的工种、年龄、到岗时间把岗位卡没了',
  RULE_STRICT: '有岗位通过了全部硬条件，只是分数没到展示线 → 该看打分参数',
}
const noMatch = computed(() => {
  const f = funnel.value
  if (!f || f.sessionsNoMatch == null || !f.noMatchCauses) return null
  const total = f.sessionsNoMatch
  const known = Object.values(f.noMatchCauses).reduce((a, b) => a + b, 0)
  return {
    total,
    sessions: f.sessions ?? 0,
    old: Math.max(0, total - known),
    items: Object.entries(f.noMatchCauses).map(([code, n]) => ({ code, n, label: dictLabel('NoMatchCause', code) || code, hint: CAUSE_HINT[code] ?? '', pct: total > 0 ? Math.round((n / total) * 100) : null })),
  }
})
const funnelEmpty = computed(() => !!funnel.value && funnel.value.opened === 0 && funnel.value.submitted === 0)
const funnelSteps = computed(() => {
  const f = funnel.value
  if (!f) return []
  const steps = [
    { label: '打开答题页', n: f.opened },
    { label: '提交答案', n: f.submitted },
    { label: '匹配到岗位', n: f.matched },
    { label: '报名', n: f.applied },
  ]
  const top = Math.max(...steps.map((s) => s.n), 1)
  return steps.map((s, i) => {
    const prev = i === 0 ? null : steps[i - 1].n
    // 超过上一步说明两步的统计来源不一致，不显示（也不截断成 100%）转化率
    const over = prev != null && s.n > prev
    return {
      ...s,
      width: s.n === 0 ? 0 : Math.max(2, Math.round((s.n / top) * 100)),
      over,
      rate: prev == null ? '' : over ? '高于上一步，不计转化率' : prev === 0 ? '' : `上一步的 ${Math.round((s.n / prev) * 100)}%`,
    }
  })
})
const funnelOver = computed(() => funnelSteps.value.some((s) => s.over))

const active = computed(() => rows.value.find((v) => v.status === 'ACTIVE') ?? null)
const draft = computed(() => rows.value.find((v) => v.status === 'DRAFT') ?? null)
const hardCount = (v: QuizView) => v.questions.filter((q) => q.matchRole === 'HARD_FILTER').length
/** 「2 多选题 + 7 单选题 + 1 区域选择 + 1 数字题 + 1 矩阵题」（按小题数） */
const typeSummary = (v: QuizView) =>
  QUESTION_TYPES.map((t) => [t.value, t.label] as const)
    .map(([t, name]) => [v.questions.filter((q) => (q.questionType ?? 'CHOICE') === t).length, name] as const)
    .filter(([n]) => n > 0)
    .map(([n, name]) => `${n} ${name}`)
    .join(' + ')

const actLabels = (v: QuizView) => [v.status === 'DRAFT' ? '编辑' : '查看', ...(v.status === 'DRAFT' ? ['删除'] : []), ...(canPublish.value && v.status === 'DRAFT' ? ['发布'] : []), ...(canPublish.value && v.status === 'ARCHIVED' ? ['回滚至此版本'] : [])]
const opsWidth = computed(() => actionsColWidth(rows.value.map((v) => ({ labels: actLabels(v) })), 80))

function open(v: QuizView) {
  void router.push(`/engine/quiz/${v.versionId}`)
}

async function createDraft() {
  if (draft.value) {
    open(draft.value)
    return
  }
  creating.value = true
  try {
    const d = await opsApi.createQuizDraft()
    ElMessage.success(`已从生效版本复制草稿「${d.name}」`)
    void router.push(`/engine/quiz/${d.versionId}`)
  } catch (e) {
    ElMessage.error(errorMessage(e))
  } finally {
    creating.value = false
  }
}

/** 发布 / 回滚：确认框里提交，确认按钮危险色描边（立即对全平台生效） */
/** 草稿建错了或不要了可以删掉；生效和归档版本要留给匹配快照回放，不能删 */
async function removeDraft(v: QuizView) {
  const ok = await confirmInBox({
    title: '删除草稿',
    text: `确定删除草稿「${v.name}」？题目修改会一并丢弃，删除后不可恢复。`,
    action: '删除',
    danger: true,
    api: () => opsApi.deleteQuizDraft(v.versionId),
  })
  if (!ok) return
  ElMessage.success('草稿已删除')
  await load()
}

async function publish(v: QuizView) {
  const rollback = v.status === 'ARCHIVED'
  const cur = active.value ? `当前生效版本「${active.value.name}」将被归档。` : ''
  const ok = await confirmInBox({
    title: rollback ? '回滚题库版本' : '发布题库版本',
    text: `${rollback ? '回滚至' : '发布'}「${v.name}」（${groupCount(v.questions)} 道题）后将立即影响全平台所有用户的问薪与匹配结果。${cur}确定继续？`,
    action: rollback ? '回滚' : '发布',
    danger: true,
    api: () => opsApi.publishQuiz(v.versionId),
    onBlocked: (why) => (blocked.value = { ...blocked.value, [v.versionId]: why }),
  })
  if (!ok) return
  ElMessage.success(rollback ? `已回滚至「${v.name}」` : `「${v.name}」已发布生效`)
  await load()
}
</script>

<template>
  <div>
    <div class="page-hd">
      <div class="hd-main">
        <h2>AI 问薪题库配置</h2>
        <p>平台唯一核心引擎的入口层 —— 最多 {{ MAX_GROUPS }} 道大题决定用户画像，画像决定匹配范围与结果。题库版本化：草稿 → 发布，可回滚到任一归档版本</p>
      </div>
      <div class="hd-acts">
        <el-button @click="router.push('/engine/match-snapshot')">匹配快照查询</el-button>
        <el-button type="primary" :loading="creating" @click="createDraft">{{ draft ? '继续编辑草稿' : '新建草稿' }}</el-button>
      </div>
    </div>

    <!-- 有版本的配置（第 11 类）：顶部信息条「当前生效版本 · 草稿状态」 -->
    <div class="card ver-bar">
      <span class="vb-k">当前生效版本</span>
      <template v-if="!loaded"><span class="vb-v">—</span></template>
      <template v-else-if="active">
        <span class="vb-v">v{{ active.versionId }}「{{ active.name }}」</span>
        <span class="t-xs">{{ fmtDateTime(active.publishedAt) }} 发布</span>
      </template>
      <span v-else class="vb-v">暂无生效版本</span>
      <span class="vb-sep">·</span>
      <span class="vb-k">草稿状态</span>
      <template v-if="!loaded"><span class="vb-v">—</span></template>
      <template v-else-if="draft">
        <span class="status-tag status-tag--info">草稿</span>
        <span class="vb-v">v{{ draft.versionId }}「{{ draft.name }}」</span>
        <span class="t-xs">{{ groupCount(draft.questions) }} 道题 · 待发布</span>
      </template>
      <template v-else>
        <span class="vb-v">无草稿</span>
        <span class="t-xs">新建草稿会复制当前生效版本</span>
      </template>
    </div>

    <div class="grid g-2 kpis">
      <div class="stat stat--icon">
        <div class="stat-l">题目总数</div>
        <IconClipboardList :size="20" class="stat-i" />
        <div class="stat-v">{{ active ? groupCount(active.questions) : '—' }}</div>
        <div class="stat-d">{{ active ? `共 ${active.questions.length} 行小题：${typeSummary(active) || '—'}` : '—' }}</div>
      </div>
      <div class="stat stat--icon">
        <div class="stat-l">硬过滤题</div>
        <IconListFilter :size="20" class="stat-i" />
        <div class="stat-v">{{ active ? hardCount(active) : '—' }}</div>
        <div class="stat-d">{{ active ? active.questions.filter((q) => q.matchRole === 'HARD_FILTER').map((q) => fieldLabel(q.profileField)).join(' · ') : '—' }}</div>
      </div>
    </div>

    <div class="card funnel">
      <div class="card__hd">
        <h3>答题漏斗</h3>
        <el-radio-group v-model="funnelDays" size="small" @change="loadFunnel">
          <el-radio-button :value="7">近 7 天</el-radio-button>
          <el-radio-button :value="30">近 30 天</el-radio-button>
        </el-radio-group>
      </div>
      <div v-loading="funnelLoading" class="card__bd">
        <div v-if="funnelLoading" class="fn-wait" />
        <div v-else-if="funnelError" class="state-box">
          <IconTriangleExclamationPoint :size="48" />
          <h4>漏斗数据加载失败</h4>
          <p>{{ funnelOffline ? '请检查网络后重新加载' : funnelError }}</p>
          <el-button type="primary" @click="loadFunnel">重新加载</el-button>
        </div>
        <div v-else-if="funnelEmpty" class="state-box">
          <IconChartColumn :size="48" />
          <h4>近 {{ funnelDays }} 天还没有人打开答题页</h4>
          <p>求职者打开 AI 问薪答题页后，这里按人去重统计各步人数</p>
        </div>
        <template v-else-if="funnel">
          <div class="chart-legend fn-legend"><span><i class="fn-swatch" />人数（按人去重）</span></div>
          <div v-for="s in funnelSteps" :key="s.label" class="fn-row">
            <span class="fn-l">{{ s.label }}</span>
            <div class="fn-bar"><i :style="{ width: s.width + '%' }" /></div>
            <span class="fn-n">{{ s.n }} 人</span>
            <span class="fn-r" :class="{ warn: s.over }">{{ s.rate }}</span>
          </div>
          <div v-if="funnelOver" class="notice-bar notice-bar--warn fn-note">
            <IconTriangleExclamationPoint :size="16" class="notice-bar-i" />
            <span>「提交答案」人数高于「打开答题页」：打开人数取自答题页的打开记录，这项记录在功能上线后才开始积累，且不经答题页直接提交的不会计入，所以会偏低。这两步之间的转化率暂不可比，后三步之间的转化率不受影响。</span>
          </div>
          <div class="t-xs fn-note">四步均为统计期内按人去重的人数（{{ funnel.from }} 起）。</div>
        </template>
      </div>
    </div>

    <div class="card tbl-card">
      <div class="card__hd">
        <h3>版本列表</h3>
        <span v-if="!canPublish" class="t-xs">发布 / 回滚需超级管理员操作</span>
      </div>
      <p v-for="(why, id) in blocked" :key="id" class="blocked-why tbl-tip" role="status">v{{ id }} {{ why }}</p>
      <el-table v-loading="loading" :data="paged" class="ops-table tbl-48" row-key="versionId">
        <el-table-column label="版本" width="80"><template #default="{ row }"><b class="ver">v{{ row.versionId }}</b></template></el-table-column>
        <el-table-column label="名称" min-width="200"><template #default="{ row }"><span class="link-cell" @click="open(row)">{{ row.name }}</span></template></el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }"><span class="status-tag" :class="`status-tag--${QUIZ_STATUS[row.status]?.tone ?? 'neutral'}`">{{ QUIZ_STATUS[row.status]?.label ?? row.status }}</span></template>
        </el-table-column>
        <el-table-column label="题目" width="210">
          <template #default="{ row }">{{ groupCount(row.questions) }} 道<span class="t-xs"> · {{ row.questions.length }} 行小题 · 硬过滤 {{ hardCount(row) }}</span></template>
        </el-table-column>
        <el-table-column label="发布时间" width="160"><template #default="{ row }">{{ fmtDateTime(row.publishedAt) }}</template></el-table-column>
        <el-table-column label="操作" :width="opsWidth" class-name="ops-col">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="open(row)">{{ row.status === 'DRAFT' ? '编辑' : '查看' }}</el-button>
            <el-button v-if="row.status === 'DRAFT'" link type="danger" size="small" @click="removeDraft(row)">删除</el-button>
            <el-button v-if="row.status === 'DRAFT' && canPublish" link type="primary" size="small" :disabled="!!blocked[row.versionId]" @click="publish(row)">发布</el-button>
            <el-button v-if="row.status === 'ARCHIVED' && canPublish" link type="primary" size="small" :disabled="!!blocked[row.versionId]" @click="publish(row)">回滚至此版本</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <div v-if="loading" class="tbl-wait" />
          <div v-else-if="error" class="state-box">
            <IconTriangleExclamationPoint :size="48" />
            <h4>题库版本加载失败</h4>
            <p>{{ offline ? '请检查网络后重新加载' : error }}</p>
            <el-button type="primary" @click="load">重新加载</el-button>
          </div>
          <div v-else class="state-box">
            <IconInbox :size="48" />
            <h4>还没有题库版本</h4>
            <p>新建草稿，编辑好题目后发布生效</p>
            <el-button type="primary" :loading="creating" @click="createDraft"><IconPlus :size="16" />新建草稿</el-button>
          </div>
        </template>
      </el-table>
      <div v-if="rows.length" class="pager">
        <el-pagination v-model:current-page="page" v-model:page-size="pageSize" :total="rows.length" :page-sizes="[10, 20, 50]" layout="total, sizes, prev, pager, next" background />
      </div>
    </div>

    <div v-if="funnel?.steps?.length" class="card steps">
      <div class="card__hd"><h3>各题进入 / 放弃人数</h3><span class="t-xs">近 {{ funnel.days }} 天 · 按当前生效题库 · 放弃 = 最远只做到这道题、之后也没提交答案</span></div>
      <el-table :data="funnel.steps" size="small">
        <el-table-column label="题号" width="70"><template #default="{ row }"><span class="tnum">第 {{ row.seq }} 题</span></template></el-table-column>
        <el-table-column label="题目" min-width="260" show-overflow-tooltip><template #default="{ row }">{{ row.stem }}</template></el-table-column>
        <el-table-column label="进入人数" width="110" align="right"><template #default="{ row }"><span class="tnum">{{ row.entered }}</span></template></el-table-column>
        <el-table-column label="在此放弃" width="110" align="right"><template #default="{ row }"><span class="tnum">{{ row.left }}</span></template></el-table-column>
        <el-table-column label="放弃率" width="110" align="right">
          <template #default="{ row }"><span class="tnum" :class="{ 'step-hot': row.entered >= 10 && row.left / row.entered >= 0.2 }">{{ row.entered ? `${Math.round((row.left / row.entered) * 100)}%` : '—' }}</span></template>
        </el-table-column>
      </el-table>
      <p v-if="funnel.steps.every((s) => s.entered === 0)" class="t-xs steps-note">这段时间还没有答题数据。数据从求职者端升级后开始记录，之前的答题不在统计里。</p>
    </div>

    <div v-if="quality" class="card steps" data-testid="quiz-quality">
      <div class="card__hd"><h3>答题质量</h3><span class="t-xs">近 {{ funnel?.days }} 天 · 共 {{ quality.sessions }} 次匹配 · 比例偏高说明题目不好答，或选项没覆盖到</span></div>
      <p v-if="!quality.sessions" class="t-xs steps-note">这段时间还没有匹配记录。</p>
      <div v-else class="qq">
        <div v-for="it in quality.items" :key="it.key" class="qq__it">
          <div class="qq__label">{{ it.label }}</div>
          <div class="qq__num tnum" :class="{ 'step-hot': it.hot }">{{ it.pct == null ? '—' : `${it.pct}%` }}</div>
          <div class="t-xs">{{ it.of ? `${it.n} / ${it.of} 次` : '还没有数据' }} · 目标不超过 {{ it.target }}%</div>
          <div class="t-xs qq__hint">{{ it.hint }}</div>
        </div>
      </div>
    </div>

    <div v-if="noMatch" class="card steps" data-testid="nomatch-stats">
      <div class="card__hd"><h3>没匹配到岗位的原因</h3><span class="t-xs">近 {{ funnel?.days }} 天 · {{ noMatch.sessions }} 次匹配里有 {{ noMatch.total }} 次没匹配到 · 求职者端只提示先放宽哪一条，不显示这里的原因</span></div>
      <p v-if="!noMatch.total" class="t-xs steps-note">这段时间每次匹配都有岗位。</p>
      <template v-else>
        <div class="qq qq--5">
          <div v-for="it in noMatch.items" :key="it.code" class="qq__it">
            <div class="qq__label">{{ it.label }}</div>
            <div class="qq__num tnum">{{ it.n }}<span class="t-xs"> 次{{ it.pct == null ? '' : ` · ${it.pct}%` }}</span></div>
            <div class="t-xs qq__hint">{{ it.hint }}</div>
          </div>
        </div>
        <p v-if="noMatch.old" class="t-xs steps-note">另有 {{ noMatch.old }} 次是记录原因之前的匹配，没有原因。</p>
      </template>
    </div>

    <div v-if="funnel?.dismiss" class="card steps" data-testid="dismiss-stats">
      <div class="card__hd"><h3>推荐被说「不合适」</h3><span class="t-xs">近 {{ funnel.days }} 天 · 求职者在匹配结果页点「这个不合适」并选的原因 · 用来检查岗位标签和题目问得准不准</span></div>
      <p v-if="!funnel.dismiss.total" class="t-xs steps-note">这段时间还没有人点「这个不合适」。</p>
      <template v-else>
        <p class="dz-sum">
          共 <b class="tnum">{{ funnel.dismiss.total }}</b> 次，<b class="tnum">{{ funnel.dismiss.users }}</b> 人。
          <span v-for="r in funnel.dismiss.byReason" :key="r.reason" class="dz-r">{{ DISMISS_TEXT[r.reason] ?? r.reason }} <b class="tnum">{{ r.cnt }}</b></span>
        </p>
        <el-table :data="funnel.dismiss.topJobs" size="small">
          <el-table-column label="岗位" min-width="220" show-overflow-tooltip><template #default="{ row }">{{ row.title || row.jobId }}</template></el-table-column>
          <el-table-column label="劳务公司" min-width="160" show-overflow-tooltip><template #default="{ row }">{{ row.companyName || '—' }}</template></el-table-column>
          <el-table-column label="被说不合适" width="110" align="right"><template #default="{ row }"><span class="tnum">{{ row.cnt }}</span></template></el-table-column>
          <el-table-column label="工资低" width="90" align="right"><template #default="{ row }"><span class="tnum">{{ row.salaryLow || '—' }}</span></template></el-table-column>
          <el-table-column label="太远" width="80" align="right"><template #default="{ row }"><span class="tnum">{{ row.tooFar || '—' }}</span></template></el-table-column>
          <el-table-column label="不想干" width="90" align="right"><template #default="{ row }"><span class="tnum">{{ row.jobType || '—' }}</span></template></el-table-column>
          <el-table-column label="工作条件" width="100" align="right"><template #default="{ row }"><span class="tnum">{{ row.shift || '—' }}</span></template></el-table-column>
          <el-table-column label="其他" width="80" align="right"><template #default="{ row }"><span class="tnum">{{ row.other || '—' }}</span></template></el-table-column>
        </el-table>
      </template>
    </div>

    <div class="grid below">
      <div class="card">
        <div class="card__hd"><h3>硬性约束</h3></div>
        <div class="card__bd">
          <ul class="rules">
            <li>大题 <b>1–{{ MAX_GROUPS }}</b> 道，题目按小题一行一行存（最多 <b>{{ MAX_ROWS }}</b> 行），同一大题的小题排在一起、在求职者端同一页</li>
            <li>题型：<b>单选 / 多选（工种）/ 区域选择（现居区域）/ 数字题（年龄 18–60）/ 矩阵题（六项条件 接受 / 不接受 / 看情况）</b>；单选、多选每题 <b>2–8</b> 个选项，编码与文字不能重复</li>
            <li>只问事实和底线：问「上一份到手」和「至少到手多少才考虑」，不问想要多少工资，不列福利；「看情况」的追问用固定选项，不让打字、不给金额</li>
            <li>追问小题用「出现条件」控制，依赖的题必须排在它前面；工种选项由在招岗位的工种自动生成</li>
            <li>必须包含：做过的工种、最低到手要求、现居区域、通勤接受度、年龄、工作条件接受度、居住安排、到岗时间；每个画像字段最多出现一次</li>
            <li>题干、提示、选项里出现禁用词时保存会被拒绝，提示里写明是第几题、哪个词</li>
            <li>发布 / 回滚立即对全平台生效，仅超级管理员可操作；匹配快照记录每次匹配使用的题库版本</li>
          </ul>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.page-hd { flex-wrap: nowrap; }
.hd-main { flex: 1; min-width: 0; }
.hd-acts { display: flex; gap: var(--space-2); flex: none; margin-left: auto; }
.hd-acts .el-button + .el-button { margin-left: 0; }
.ver-bar { display: flex; align-items: center; flex-wrap: wrap; gap: var(--space-2); padding: var(--space-3) var(--space-4); margin-bottom: var(--space-gap); font-size: var(--font-size-aux); }
.vb-k { color: var(--text-2); }
.vb-v { color: var(--text-1); font-weight: var(--font-weight-semibold); }
.vb-sep { color: var(--text-3); margin: 0 var(--space-2); }
.kpis { gap: var(--space-gap); margin-bottom: var(--space-gap); }
.funnel { margin-bottom: var(--space-gap); }
.steps { margin-top: var(--space-gap); }
.dz-sum { margin: 0; padding: var(--space-3) var(--space-4); font-size: var(--font-size-body); line-height: 22px; color: var(--text-2); }
.dz-r { display: inline-block; margin-left: var(--space-4); }
.steps-note { padding: var(--space-3) var(--space-4); color: var(--text-3); }
.step-hot { color: var(--danger-text); font-weight: var(--font-weight-semibold); }
.qq { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-4); padding: var(--space-3) var(--space-4) var(--space-4); }
.qq__it { display: flex; flex-direction: column; gap: var(--space-1); min-width: 0; }
.qq__label { font-size: var(--font-size-body); color: var(--text-2); }
.qq__num { font-size: var(--font-size-h2); line-height: 32px; font-weight: var(--font-weight-semibold); color: var(--text-1); }
.qq__hint { color: var(--text-3); }
.qq--5 { grid-template-columns: repeat(5, minmax(0, 1fr)); }
.fn-wait { height: 160px; }
.fn-legend { margin-bottom: var(--space-2); }
.fn-swatch { background: var(--chart-1); }
.fn-row { display: grid; grid-template-columns: 96px minmax(0, 1fr) 72px 150px; align-items: center; gap: var(--space-3); padding: var(--space-2) 0; }
.fn-l { font-size: var(--font-size-aux); color: var(--text-2); }
.fn-bar { height: 12px; background: var(--bg-fill); border-radius: var(--radius-tag); overflow: hidden; }
.fn-bar i { display: block; height: 100%; background: var(--chart-1); border-radius: var(--radius-tag); }
.fn-n { text-align: right; font-size: var(--font-size-min); color: var(--text-2); font-variant-numeric: tabular-nums; }
.fn-r { font-size: var(--font-size-min); color: var(--text-3); white-space: nowrap; }
.fn-r.warn { color: var(--warning-text); }
.fn-note { margin-top: var(--space-2); }
.tbl-tip { margin: var(--space-3) var(--space-4) 0; }
.tbl-wait { height: 160px; }
.ver { font-weight: var(--font-weight-semibold); color: var(--text-1); }
.below { gap: var(--space-gap); margin-top: var(--space-gap); }
.plain { margin: 0; font-size: var(--font-size-aux); color: var(--text-2); }
.rules { margin: 0; padding-left: 18px; font-size: var(--font-size-aux); line-height: 1.9; color: var(--text-2); }
.rules b { color: var(--text-1); font-weight: var(--font-weight-semibold); }
.state-box .el-button svg { margin-right: var(--space-1); }
</style>
