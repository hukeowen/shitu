<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { errorMessage, isApiError, opsApi, useDict, type QuizView } from '@shitu/api-client'
import { IconChevronDown, IconChevronUp, IconInbox, IconPlus, IconTriangleExclamationPoint, IconX } from '@shitu/ui-icons'
import { confirmInBox, isBlocked, isNetwork } from '@/composables/boxSubmit'
import { confirmAction } from '@/composables/useRemark'
import { QUIZ_PUBLISH_ROLES } from '@/router/menu'
import { useAuthStore } from '@/stores/auth'
import { fmtDateTime } from '@/utils/format'
import QuizPreview from './QuizPreview.vue'
import {
  FOLLOW_UP_MAX,
  FOLLOW_UP_OPTIONS_MAX,
  MATCH_ROLES,
  MATRIX_COLUMNS,
  MAX_GROUPS,
  MAX_OPTIONS,
  MAX_PICK_LIMIT,
  MAX_QUESTIONS,
  MAX_ROWS,
  QUESTION_TYPES,
  QUIZ_STATUS,
  STEM_MAX,
  ageRange,
  blankOption,
  blankQuestion,
  fieldMeta as metaOf,
  fieldsOf,
  isV3,
  nextKey,
  resetForType,
  showIfTargets,
  typeLabel,
  typesFor as typesOf,
  toEditQuestion,
  toQuizQuestions,
  validate,
  type EditOption,
  type EditQuestion,
} from './quizMeta'

/**
 * P-12 题库版本详情：草稿可编辑（题目顺序、画像字段、匹配作用、选项），其余版本只读。
 * 题库 v3（D-65）：7 道大题、按小题一行一行编辑，每行有大题号（同一大题的几行在求职者端同一页）；
 * 题型多了多选（最多选几个、互斥选项、工种选项由在招岗位自动生成）和区域选择；追问小题用「出现条件」控制；
 * 矩阵题「看情况」的追问用固定选项。旧题库（v1 / v2）的归档版本照旧能打开查看、回滚。
 * 保存 / 发布时后端的校验文案（含禁用词）原样显示。
 */
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const canPublish = computed(() => auth.hasAnyRole(QUIZ_PUBLISH_ROLES))

const versionId = computed(() => Number(route.params.versionId))
const view = shallowRef<QuizView | null>(null)
const loading = ref(false)
const loadError = ref('')
/** 版本不存在（给「返回列表」）和加载失败（给「重新加载」，断网与否分文案）分开 */
const missing = ref(false)
const offline = ref(false)
const saving = ref(false)
/** 保存 / 发布被后端业务拒绝的原因：留在页面头按钮下方，被拒的按钮置灰；改动内容后再放开保存 */
const saveWhy = ref('')
const publishWhy = ref('')
const publishing = ref(false)

const name = ref('')
const qs = ref<EditQuestion[]>([])
const savedSnapshot = ref('')
const showIssues = ref(false)

const readonly = computed(() => view.value?.status !== 'DRAFT')
const { options: dictOptions, label: dictLabel } = useDict()
/** 这套题是题库 v3 的结构（有「做过的工种」）还是旧结构：字段清单、校验规则跟着变 */
const v3 = computed(() => isV3(qs.value))
const FIELDS = computed(() => fieldsOf(v3.value))
const fieldMeta = (f: string) => metaOf(f, v3.value)
const typesFor = (f: string) => typesOf(f, v3.value)
const kindOf = (q: EditQuestion) => fieldMeta(q.profileField)?.kind ?? 'enum'
const AGE = computed(() => ageRange(v3.value))
const groupTotal = computed(() => new Set(qs.value.map((q) => q.groupNo)).size)
/** 工种选项由在招岗位自动生成时，库里的固定选项只读 */
const optRo = (q: EditQuestion) => readonly.value || (q.questionType === 'MULTI' && q.dynamic)
/**
 * 页头只显示一次版本号和状态：名称常以版本号开头（「v2 草稿」「v1.0 初始题库」），
 * 去掉开头的版本号；剩下的部分若只是状态名（已由状态标签表达）或为空，就不再显示。
 */
const titleName = computed(() => {
  const v = view.value
  if (!v) return '题库版本'
  const rest = (dirty.value || !readonly.value ? name.value : v.name).trim().replace(new RegExp(`^v${versionId.value}(\\.\\d+)*(?!\\d)\\s*`, 'i'), '').trim()
  return rest === QUIZ_STATUS[v.status]?.label ? '' : rest
})
const snapshot = () => JSON.stringify({ n: name.value.trim(), q: toQuizQuestions(qs.value) })
const dirty = computed(() => !readonly.value && !!view.value && snapshot() !== savedSnapshot.value)

function apply(v: QuizView) {
  view.value = v
  name.value = v.name
  qs.value = v.questions.map(toEditQuestion)
  savedSnapshot.value = snapshot()
  showIssues.value = false
}

async function load() {
  loading.value = true
  loadError.value = ''
  missing.value = false
  offline.value = false
  saveWhy.value = ''
  publishWhy.value = ''
  try {
    apply(await opsApi.quizVersion(versionId.value))
  } catch (e) {
    view.value = null
    missing.value = isApiError(e) && e.status === 404
    offline.value = isNetwork(e)
    loadError.value = missing.value ? '题库版本不存在' : errorMessage(e, '加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}
watch(versionId, load, { immediate: true })
// 改了内容就重新放开「保存草稿」
watch(() => (view.value ? snapshot() : ''), () => (saveWhy.value = ''))

// ---------- 校验 / 预览 ----------
const issues = computed(() => (readonly.value ? [] : validate(qs.value)))
const errors = computed(() => issues.value.filter((i) => !i.warn))
const warns = computed(() => issues.value.filter((i) => i.warn))
const issuesOf = (i: number) => issues.value.filter((x) => x.q === i)
const preview = computed(() => toQuizQuestions(qs.value))
const usedFields = computed(() => new Set(qs.value.map((q) => q.profileField)))
const unusedFields = computed(() => FIELDS.value.filter((f) => !usedFields.value.has(f.field)))
const atLimit = computed(() => (v3.value ? qs.value.length >= MAX_ROWS : qs.value.length >= MAX_QUESTIONS))

// ---------- 编辑操作 ----------
function move<T>(arr: T[], i: number, d: -1 | 1) {
  const j = i + d
  if (j < 0 || j >= arr.length) return
  const [x] = arr.splice(i, 1)
  arr.splice(j, 0, x)
}
/** 题目上移 / 下移。题库 v3：相邻两行不在同一大题时，先把这一行并进旁边那道大题（位置不变），再点一次才换位置 */
function moveQuestion(i: number, d: -1 | 1) {
  const j = i + d
  if (j < 0 || j >= qs.value.length) return
  if (v3.value && qs.value[i].groupNo !== qs.value[j].groupNo) {
    qs.value[i].groupNo = qs.value[j].groupNo
    return
  }
  move(qs.value, i, d)
}
/** 三道追问小题：新增时接在它依赖的那道题后面、同一大题，并带上默认的出现条件 */
const FOLLOW: Record<string, { after: string; codes?: string[]; notCodes?: string[] }> = {
  job_reject: { after: 'job_history', notCodes: ['NONE_DONE'] },
  commute_cond: { after: 'commute', codes: ['FLEXIBLE'] },
  relocate: { after: 'commute_cond', codes: ['RELOCATE'] },
}
function addQuestion(field: string) {
  if (atLimit.value) return
  if (!v3.value) {
    const q = blankQuestion(field, false, qs.value.length + 1)
    // 旧题库：硬过滤题插到最后一道硬过滤题之后，保持「硬过滤在前」
    if (q.matchRole === 'HARD_FILTER') {
      const lastHard = qs.value.map((x) => x.matchRole).lastIndexOf('HARD_FILTER')
      qs.value.splice(lastHard + 1, 0, q)
    } else qs.value.push(q)
    return
  }
  const f = FOLLOW[field]
  const at = f ? qs.value.findIndex((x) => x.profileField === f.after) : -1
  if (f && at >= 0) {
    const q = blankQuestion(field, true, qs.value[at].groupNo)
    Object.assign(q, { showIfField: f.after, showIfCodes: f.codes ?? [], showIfNotCodes: f.notCodes ?? [] })
    qs.value.splice(at + 1, 0, q)
    return
  }
  // 其余的题：排在最后，另起一道大题（大题满了就并进最后一道）
  const last = qs.value.length ? qs.value[qs.value.length - 1].groupNo : 0
  qs.value.push(blankQuestion(field, true, groupTotal.value < MAX_GROUPS ? last + 1 : Math.max(1, last)))
}
async function removeQuestion(i: number) {
  const q = qs.value[i]
  if (q.stem.trim() && !(await confirmAction('删除题目', `确定删除 Q${i + 1}「${q.stem}」？保存后生效。`, true))) return
  qs.value.splice(i, 1)
}
function onFieldChange(q: EditQuestion) {
  if (fieldMeta(q.profileField)?.hardOnly) q.matchRole = 'HARD_FILTER'
  else if (v3.value) q.matchRole = fieldMeta(q.profileField)?.role ?? q.matchRole
  if (q.profileField !== 'locked_region') q.options.forEach((o) => (o.needRegion = false))
  // 换了字段：原来的选项取值对不上新字段，清掉重来
  q.options = []
  resetForType(q, v3.value)
}
function addOption(q: EditQuestion) {
  if (q.options.length < MAX_OPTIONS) q.options.push(blankOption(q.options, v3.value))
}
/** 题库 v3：选了画像值，编码跟着用同一个值（答案按编码提交、匹配按画像值解析，两者一致最不容易错）；文字没填时带出字典里的叫法 */
function onValuePick(q: EditQuestion, o: EditOption) {
  if (!v3.value) return
  const vals = fieldMeta(q.profileField)?.values?.() ?? []
  if (!o.code.trim() || vals.some((v) => v.value === o.code.trim())) o.code = o.value
  if (!o.label.trim()) o.label = vals.find((v) => v.value === o.value)?.label ?? ''
}
/** 工种多选（手工维护时）：编码就是工种，画像值跟着编码 */
function onJobPick(q: EditQuestion, o: EditOption) {
  o.value = o.code
  if (!o.label.trim()) o.label = fieldMeta(q.profileField)?.values?.().find((v) => v.value === o.code)?.label ?? ''
}
function addFollowUp(q: EditQuestion) {
  if (q.followUpOptions.length < FOLLOW_UP_OPTIONS_MAX) q.followUpOptions.push({ key: nextKey(), code: '', label: '' })
}
function onFollowUpPick(f: { code: string; label: string }) {
  if (!f.label.trim()) f.label = dictLabel('ConditionFollowUp', f.code)
}
/** 出现条件能依赖的题（排在前面的单选 / 多选题）和它的选项 */
const targetsOf = (i: number) => showIfTargets(qs.value, i)
const targetCodes = (i: number, q: EditQuestion) => targetsOf(i).find((t) => t.field === q.showIfField)?.codes ?? []
function onShowIfField(q: EditQuestion) {
  q.showIfCodes = []
  q.showIfNotCodes = []
}

// ---------- 保存 / 发布 ----------
async function save(): Promise<boolean> {
  if (!view.value || readonly.value) return false
  showIssues.value = true
  if (errors.value.length) {
    ElMessage.error(`还有 ${errors.value.length} 处问题需要修正`)
    return false
  }
  saving.value = true
  try {
    const v = await opsApi.saveQuizDraft(view.value.versionId, name.value.trim() || undefined, toQuizQuestions(qs.value))
    apply(v)
    ElMessage.success('草稿已保存')
    return true
  } catch (e) {
    // 先复位提交中再弹提示
    saving.value = false
    ElMessage.error(errorMessage(e, '保存失败'))
    // 后端的校验文案（第几题、哪个禁用词）原样留在操作条上
    if (isBlocked(e)) saveWhy.value = errorMessage(e)
    return false
  } finally {
    saving.value = false
  }
}

async function publish() {
  const v = view.value
  if (!v || v.status === 'ACTIVE') return
  const rollback = v.status === 'ARCHIVED'
  publishing.value = true
  try {
    if (dirty.value && !(await save())) return
    // 确认框里提交（规范「Page States」），确认按钮危险色描边：发布 / 回滚立即对全平台生效
    const ok = await confirmInBox({
      title: rollback ? '回滚题库版本' : '发布题库版本',
      text: `${rollback ? '回滚至' : '发布'}「${v.name}」（${new Set(v.questions.map((x) => x.groupNo ?? x.seq)).size} 道题）后将立即影响全平台所有用户的问薪与匹配结果，原生效版本将被归档。确定继续？`,
      action: rollback ? '回滚' : '发布',
      danger: true,
      api: async () => apply(await opsApi.publishQuiz(v.versionId)),
      onBlocked: (why) => (publishWhy.value = why),
    })
    if (ok) ElMessage.success(rollback ? '已回滚，该版本已生效' : '已发布生效')
  } finally {
    publishing.value = false
  }
}

/** 操作条里置灰的按钮为什么不能点（规范「本来就不能做的操作直接置灰写原因」） */
const opHint = computed(() => {
  const v = view.value
  if (!v) return loading.value ? '题库版本加载中…' : '题库版本没加载出来，不能保存或发布'
  const r: string[] = []
  if (v.status === 'ACTIVE') r.push('生效版本只读：修改请新建草稿')
  else if (v.status === 'ARCHIVED') r.push('归档版本只读，不能保存或发布')
  else if (!dirty.value) r.push('草稿没有未保存的修改')
  else r.push('有未保存的修改，发布时会先保存')
  if (v.status === 'DRAFT' && errors.value.length) r.push(`还有 ${errors.value.length} 处错误，修正后才能保存和发布`)
  if (v.status !== 'ARCHIVED') r.push('回滚只针对归档版本')
  if (!canPublish.value) r.push('发布 / 回滚需超级管理员操作')
  return r.join('；')
})

async function newDraft() {
  try {
    const d = await opsApi.createQuizDraft()
    ElMessage.success(d.versionId === versionId.value ? '已是草稿' : `已打开草稿「${d.name}」`)
    void router.push(`/engine/quiz/${d.versionId}`)
  } catch (e) {
    ElMessage.error(errorMessage(e))
  }
}

// ---------- 离开提醒 ----------
onBeforeRouteLeave(async () => {
  if (!dirty.value) return true
  return confirmAction('放弃修改', '草稿有未保存的修改，离开后将丢失。确定离开？', true)
})
const beforeUnload = (e: BeforeUnloadEvent) => {
  if (dirty.value) e.preventDefault()
}
onMounted(() => window.addEventListener('beforeunload', beforeUnload))
onBeforeUnmount(() => window.removeEventListener('beforeunload', beforeUnload))
</script>

<template>
  <div class="editor">
    <div class="page-hd">
      <div>
        <h2 class="ttl">
          <span>v{{ versionId }}</span>
          <span v-if="titleName">{{ titleName }}</span>
          <span v-if="view" class="status-tag" :class="`status-tag--${QUIZ_STATUS[view.status]?.tone ?? 'neutral'}`">{{ QUIZ_STATUS[view.status]?.label }}</span>
          <span v-if="dirty" class="status-tag status-tag--warning">未保存</span>
        </h2>
        <p v-if="view">
          <template v-if="view.status === 'DRAFT'">草稿编辑：保存为整体替换，发布后对全平台生效</template>
          <template v-else-if="view.status === 'ACTIVE'">当前生效版本，{{ fmtDateTime(view.publishedAt) }} 发布 · 只读；修改请新建草稿</template>
          <template v-else>已归档版本 · 只读{{ view.publishedAt ? `，曾于 ${fmtDateTime(view.publishedAt)} 发布` : '' }}</template>
        </p>
      </div>
      <div class="spacer" />
      <div class="hd-acts">
        <el-button v-if="view?.status === 'ACTIVE'" @click="newDraft">基于此版本新建草稿</el-button>
        <el-button @click="router.push('/engine/quiz')">返回列表</el-button>
      </div>
    </div>

    <!-- 有版本的配置（第 11 类）：保存草稿 / 发布 / 回滚的位置固定，长表单往下滚时吸顶；用不了时置灰，原因写在左边 -->
    <div class="card op-bar">
      <div class="op-why">
        <span v-if="saveWhy || publishWhy" class="blocked-why hd-why" role="alert">{{ saveWhy || publishWhy }}</span>
        <span v-else class="t-xs">{{ opHint }}</span>
      </div>
      <div class="op-acts">
        <el-button class="btn-steady" type="primary" :loading="saving && !publishing" :disabled="view?.status !== 'DRAFT' || !dirty || !!saveWhy || publishing" @click="save">保存草稿</el-button>
        <el-button
          class="btn-steady"
          :loading="publishing && view?.status === 'DRAFT'"
          :disabled="view?.status !== 'DRAFT' || !canPublish || !!publishWhy || errors.length > 0 || (saving && !publishing)"
          @click="publish"
        >发布生效</el-button>
        <el-button class="btn-steady" :loading="publishing && view?.status === 'ARCHIVED'" :disabled="view?.status !== 'ARCHIVED' || !canPublish || !!publishWhy" @click="publish">回滚至此版本</el-button>
      </div>
    </div>

    <div v-if="loading && !view" v-loading="true" class="card loading-box" />
    <div v-else-if="!view" class="card">
      <div v-if="missing" class="state-box">
        <IconInbox :size="48" />
        <h4>题库版本不存在</h4>
        <p>v{{ versionId }} 可能已被删除，回到版本列表看看现有的版本</p>
        <el-button type="primary" @click="router.push('/engine/quiz')">返回列表</el-button>
      </div>
      <div v-else class="state-box">
        <IconTriangleExclamationPoint :size="48" />
        <h4>题库版本加载失败</h4>
        <p>{{ offline ? '请检查网络后重新加载' : loadError || '加载失败，可以稍后重新加载' }}</p>
        <el-button type="primary" :loading="loading" @click="load">重新加载</el-button>
      </div>
    </div>

    <div v-else class="layout">
      <div class="left">
        <div class="card meta">
          <div class="card__bd row">
            <label class="lbl" for="quiz-name">版本名称</label>
            <el-input id="quiz-name" v-model="name" :disabled="readonly" maxlength="32" :show-word-limit="!readonly" class="name-in" :placeholder="readonly ? '—' : '如：v1.3 住宿题简化'" />
            <div class="spacer" />
            <span v-if="v3" class="t-xs">{{ groupTotal }} / {{ MAX_GROUPS }} 道大题 · {{ qs.length }} / {{ MAX_ROWS }} 行小题 · 同一大题的小题排在一起</span>
            <span v-else class="t-xs">旧题库结构 · {{ qs.length }} / {{ MAX_QUESTIONS }} 题 · 硬过滤题必须前置</span>
          </div>
        </div>

        <div v-if="showIssues && issues.length" class="notice-bar" :class="errors.length ? 'notice-bar--danger' : 'notice-bar--warn'">
          <IconTriangleExclamationPoint :size="16" class="notice-bar-i" />
          <div>
            <b>{{ errors.length ? `${errors.length} 处错误需修正后才能保存` : '可以保存，但请留意以下提示' }}</b>
            <ul class="issues">
              <li v-for="(it, i) in issues" :key="i" :class="{ w: it.warn }">{{ it.warn ? '提示' : '错误' }} · {{ it.msg }}</li>
            </ul>
          </div>
        </div>

        <div v-for="(q, i) in qs" :key="q.key" class="card qcard" :class="{ bad: showIssues && issuesOf(i).some((x) => !x.warn) }">
          <div class="card__hd">
            <div class="qhd">
              <span class="qn">Q{{ i + 1 }}</span>
              <span v-if="v3" class="status-tag status-tag--neutral">第 {{ q.groupNo }} 大题</span>
              <span class="status-tag" :class="q.matchRole === 'HARD_FILTER' ? 'status-tag--warning' : 'status-tag--info'">{{ q.matchRole === 'HARD_FILTER' ? '硬过滤' : '软打分' }}</span>
              <span class="status-tag">{{ typeLabel(q.questionType) }}</span>
              <span v-if="q.showIfField" class="status-tag">追问</span>
              <span class="t-xs" :title="q.profileField">{{ fieldMeta(q.profileField)?.label ?? q.profileField }}</span>
            </div>
            <div v-if="!readonly" class="qops">
              <el-button size="small" :disabled="i === 0" @click="moveQuestion(i, -1)">上移</el-button>
              <el-button size="small" :disabled="i === qs.length - 1" @click="moveQuestion(i, 1)">下移</el-button>
              <el-button size="small" @click="removeQuestion(i)">删除</el-button>
            </div>
          </div>
          <div class="card__bd">
            <el-form label-width="76px" label-position="left" size="default" :disabled="readonly" @submit.prevent>
              <div class="frow">
                <el-form-item v-if="v3" label="大题号">
                  <el-input-number v-model="q.groupNo" :min="1" :max="MAX_GROUPS" :controls="!readonly" controls-position="right" class="w-group" />
                </el-form-item>
                <el-form-item label="题型">
                  <el-select v-model="q.questionType" class="w-type" :disabled="readonly || !!fieldMeta(q.profileField)?.fixedType">
                    <el-option v-for="t in (readonly ? QUESTION_TYPES : typesFor(q.profileField))" :key="t.value" :value="t.value" :label="t.label" />
                  </el-select>
                </el-form-item>
                <el-form-item label="画像字段">
                  <el-select v-model="q.profileField" class="w-field" @change="onFieldChange(q)">
                    <el-option
                      v-for="f in FIELDS"
                      :key="f.field"
                      :value="f.field"
                      :label="f.label"
                      :disabled="f.field !== q.profileField && usedFields.has(f.field)"
                    >
                      <span class="opt-l">{{ f.label }}</span><span class="opt-c">{{ f.field }}</span>
                    </el-option>
                  </el-select>
                </el-form-item>
                <el-form-item label="匹配作用">
                  <el-radio-group v-model="q.matchRole">
                    <el-radio-button v-for="r in MATCH_ROLES" :key="r.value" :value="r.value">{{ r.label }}</el-radio-button>
                  </el-radio-group>
                </el-form-item>
              </div>
              <p v-if="fieldMeta(q.profileField)" class="fdesc t-xs">{{ fieldMeta(q.profileField)?.desc }}</p>
              <el-form-item label="题干" required>
                <el-input v-model="q.stem" :maxlength="STEM_MAX" :show-word-limit="!readonly" :placeholder="readonly ? '—' : '如：你能接受进工厂上班吗？'" />
              </el-form-item>
              <el-form-item label="提示">
                <el-input v-model="q.hint" maxlength="60" :placeholder="readonly ? '—' : '选填，题干下方的补充说明'" />
              </el-form-item>
              <!-- 追问小题：前面某道小题选了（或没选）指定选项才出现 -->
              <template v-if="v3 && i > 0 && (!readonly || q.showIfField)">
                <el-form-item label="出现条件">
                  <div class="showif">
                    <el-select v-model="q.showIfField" clearable class="w-field" :placeholder="readonly ? '—' : '总是出现'" @change="onShowIfField(q)">
                      <el-option v-for="t in targetsOf(i)" :key="t.field" :value="t.field" :label="`看「${t.label}」怎么答`" />
                    </el-select>
                    <template v-if="q.showIfField">
                      <el-select v-model="q.showIfCodes" multiple collapse-tags collapse-tags-tooltip class="w-codes" :placeholder="readonly ? '不限' : '选了其中任意一个才出现'">
                        <el-option v-for="c in targetCodes(i, q)" :key="c.value" :value="c.value" :label="c.label" />
                      </el-select>
                      <el-select v-model="q.showIfNotCodes" multiple collapse-tags collapse-tags-tooltip class="w-codes" :placeholder="readonly ? '不限' : '选了其中任意一个就不出现'">
                        <el-option v-for="c in targetCodes(i, q)" :key="c.value" :value="c.value" :label="c.label" />
                      </el-select>
                    </template>
                  </div>
                </el-form-item>
                <p v-if="!readonly" class="fdesc t-xs">不设 = 总是出现。设了以后，只有排在前面的那道小题答案符合条件，这道追问才出现（两个框可以只填一个）；不出现的小题求职者不用答。</p>
              </template>
            </el-form>

            <!-- 数字题：范围与单位 -->
            <div v-if="q.questionType === 'NUMBER'" class="opts nconf">
              <el-form label-width="76px" label-position="left" :disabled="readonly" @submit.prevent>
                <div class="frow">
                  <el-form-item label="最小值">
                    <el-input-number v-model="q.min" :min="q.profileField === 'age' ? AGE.min : 0" :max="q.profileField === 'age' ? AGE.max : 999" :controls="!readonly" controls-position="right" />
                  </el-form-item>
                  <el-form-item label="最大值">
                    <el-input-number v-model="q.max" :min="q.profileField === 'age' ? AGE.min : 0" :max="q.profileField === 'age' ? AGE.max : 999" :controls="!readonly" controls-position="right" />
                  </el-form-item>
                  <el-form-item label="单位">
                    <el-input v-model="q.unit" maxlength="8" class="w-unit" :placeholder="readonly ? '—' : '如：岁'" />
                  </el-form-item>
                  <el-form-item v-if="v3 && q.profileField === 'age'" label="填法">
                    <el-checkbox v-model="q.birth" :disabled="readonly">选出生年月，自动换算年龄</el-checkbox>
                  </el-form-item>
                </div>
              </el-form>
              <p class="t-xs">求职者端{{ q.birth ? '点开选出生的年和月，自动换算成年龄（只保存年龄，不保存生日）' : '是一个大数字输入框' }}，超出范围不能进下一题{{ v3 && q.profileField === 'age' ? `；年龄范围只能在 ${AGE.min}–${AGE.max} 岁之间` : '' }}</p>
            </div>

            <!-- 区域选择题：没有选项 -->
            <div v-else-if="q.questionType === 'AREA'" class="opts">
              <p class="t-xs area-note">区域选择题没有选项：求职者依次选省、市、区县（都要选），镇 / 街道可以不填（最多 30 字）。</p>
            </div>

            <div v-else class="opts" :class="{ v3 }">
              <div v-if="q.questionType === 'MATRIX'" class="mconf">
                <el-form label-width="76px" label-position="left" :disabled="readonly" @submit.prevent>
                  <el-form-item label="追问">
                    <el-input v-model="q.followUp" :maxlength="FOLLOW_UP_MAX" :show-word-limit="!readonly" :placeholder="readonly ? '—' : '选「看情况」时显示，如：什么情况下可以？（不填 = 不追问）'" />
                  </el-form-item>
                </el-form>
                <p class="t-xs">每一行是一个条件，求职者对每行选「{{ MATRIX_COLUMNS.join(' / ') }}」（固定三列）；追问只做中性提问，不要给金额</p>
                <!-- 「看情况」的追问选项：固定几个，不让求职者打字 -->
                <div v-if="v3 || q.followUpOptions.length" class="fu">
                  <div class="fu-t">追问的固定选项（{{ q.followUpOptions.length }} / {{ FOLLOW_UP_OPTIONS_MAX }}）<span class="t-xs">某一行选了「看情况」，就让他从这里选一个；一个都不设 = 让他自己打字</span></div>
                  <div v-for="(f, k) in q.followUpOptions" :key="f.key" class="fu-row">
                    <el-select v-model="f.code" :disabled="readonly" :placeholder="readonly ? '—' : '选择含义'" @change="onFollowUpPick(f)">
                      <el-option v-for="d in dictOptions('ConditionFollowUp')" :key="d.value" :value="d.value" :label="d.label" :disabled="d.value !== f.code && q.followUpOptions.some((x) => x.code === d.value)">
                        <span class="opt-l">{{ d.label }}</span><span class="opt-c">{{ d.value }}</span>
                      </el-option>
                    </el-select>
                    <el-input v-model="f.label" :disabled="readonly" maxlength="20" :placeholder="readonly ? '—' : '求职者看到的文字'" />
                    <el-button v-if="!readonly" link size="small" type="danger" aria-label="删除追问选项" @click="q.followUpOptions.splice(k, 1)"><IconX :size="16" /></el-button>
                    <span v-else />
                  </div>
                  <el-button v-if="!readonly" size="small" class="addopt" :disabled="q.followUpOptions.length >= FOLLOW_UP_OPTIONS_MAX" @click="addFollowUp(q)"><IconPlus :size="14" />新增追问选项</el-button>
                </div>
              </div>
              <!-- 多选题：最多选几个、互斥选项、工种选项来源 -->
              <div v-if="q.questionType === 'MULTI'" class="mconf">
                <el-form label-width="76px" label-position="left" :disabled="readonly" @submit.prevent>
                  <div class="frow">
                    <el-form-item label="最多选">
                      <el-input-number v-model="q.maxPick" :min="1" :max="MAX_PICK_LIMIT" :controls="!readonly" controls-position="right" :placeholder="readonly ? '不限' : '不填 = 不限'" class="w-pick" />
                    </el-form-item>
                    <el-form-item label="互斥选项">
                      <el-select v-model="q.exclusive" multiple class="w-codes" :placeholder="readonly ? '无' : '选了它就不能再选别的'">
                        <el-option v-for="o in q.options.filter((x) => x.code.trim())" :key="o.key" :value="o.code.trim()" :label="o.label || o.code" />
                      </el-select>
                    </el-form-item>
                    <el-form-item label="选项来源">
                      <el-switch v-model="q.dynamic" active-text="由在招岗位的工种自动生成" inactive-text="手工维护" />
                    </el-form-item>
                  </div>
                </el-form>
                <p v-if="q.dynamic" class="t-xs">工种选项由在招岗位的工种自动生成：求职者看到的是平台当前有在招岗位的工种（按工种字典的顺序，一个在招岗位都没有时列出全部工种），后面接下面这几个固定选项。固定选项只读，要改先把「选项来源」切到手工维护。</p>
                <p v-else class="t-xs">手工维护：求职者只看到下面列出的选项，编码必须是工种或固定的「{{ q.profileField === 'job_reject' ? '没有' : '都没做过' }}」。平台没有在招岗位的工种不要列。</p>
              </div>
              <div class="orow ohd" :class="`k-${kindOf(q)}`">
                <span>{{ kindOf(q) === 'job' ? '工种（编码）' : '编码' }}</span><span>{{ q.questionType === 'MATRIX' ? '行文字' : '选项文字' }}</span><span>副标题</span>
                <template v-if="kindOf(q) === 'range'"><span>最低（元）</span><span>最高（元）</span><span /></template>
                <template v-else-if="kindOf(q) === 'salary'"><span>工资档</span><span>到手下限（元）</span><span>到手上限（元）</span></template>
                <template v-else-if="kindOf(q) !== 'job'">
                  <span>{{ kindOf(q) === 'number' ? '年限（年）' : q.questionType === 'MATRIX' ? (v3 ? '条件' : '班次') : '画像值' }}</span>
                  <span>{{ q.profileField === 'locked_region' ? '需选城市' : '' }}</span>
                </template>
                <span />
              </div>
              <div v-for="(o, j) in q.options" :key="o.key" class="orow" :class="`k-${kindOf(q)}`">
                <!-- 工种多选：编码就是工种 -->
                <el-select v-if="kindOf(q) === 'job'" v-model="o.code" :disabled="optRo(q)" filterable :placeholder="readonly ? '—' : '选择工种'" @change="onJobPick(q, o)">
                  <el-option v-for="v in fieldMeta(q.profileField)?.values?.() ?? []" :key="v.value" :value="v.value" :label="v.label" :disabled="v.value !== o.code && q.options.some((x) => x.code === v.value)">
                    <span class="opt-l">{{ v.label }}</span><span class="opt-c">{{ v.value }}</span>
                  </el-option>
                </el-select>
                <el-input v-else v-model="o.code" :disabled="readonly" :maxlength="v3 ? 20 : 4" :placeholder="readonly || !v3 ? '' : '跟画像值一样'" />
                <el-input v-model="o.label" :disabled="optRo(q)" maxlength="40" :placeholder="readonly ? '—' : '选项文字'" />
                <el-input v-model="o.sub" :disabled="optRo(q)" maxlength="20" :placeholder="readonly ? '—' : '选填'" />
                <template v-if="kindOf(q) === 'range'">
                  <el-input-number v-model="o.min" :disabled="readonly" :controls="!readonly" :min="0" :max="100000" :step="500" controls-position="right" />
                  <el-input-number v-model="o.max" :disabled="readonly" :controls="!readonly" :min="0" :max="100000" :step="500" controls-position="right" />
                  <span />
                </template>
                <template v-else-if="kindOf(q) === 'salary'">
                  <el-select v-model="o.value" :disabled="readonly" :placeholder="readonly ? '—' : '选择工资档'" @change="onValuePick(q, o)">
                    <el-option v-for="v in fieldMeta(q.profileField)?.values?.() ?? []" :key="v.value" :value="v.value" :label="v.label" />
                  </el-select>
                  <!-- 「不确定」这一档不用填到手区间 -->
                  <el-input-number v-model="o.min" :disabled="readonly || o.value === 'UNKNOWN'" :controls="false" :min="0" :max="99999" :placeholder="o.value === 'UNKNOWN' ? '不用填' : ''" />
                  <el-input-number v-model="o.max" :disabled="readonly || o.value === 'UNKNOWN'" :controls="false" :min="0" :max="99999" :placeholder="o.value === 'UNKNOWN' ? '不用填' : ''" />
                </template>
                <template v-else-if="kindOf(q) !== 'job'">
                  <el-input v-if="kindOf(q) === 'number'" v-model="o.value" :disabled="readonly" maxlength="2" :placeholder="readonly ? '—' : '年限，如 1'" />
                  <el-select v-else v-model="o.value" :disabled="readonly" filterable :allow-create="!v3" clearable :placeholder="readonly ? '—' : q.questionType === 'MATRIX' ? '选择是哪一项' : '选择画像值'" @change="onValuePick(q, o)">
                    <el-option v-for="v in fieldMeta(q.profileField)?.values?.() ?? []" :key="v.value" :value="v.value" :label="v.label">
                      <span class="opt-l">{{ v.label }}</span><span class="opt-c">{{ v.value }}</span>
                    </el-option>
                  </el-select>
                  <span class="cc">
                    <el-checkbox v-if="q.profileField === 'locked_region'" v-model="o.needRegion" :disabled="readonly" />
                  </span>
                </template>
                <span v-if="!optRo(q)" class="oops">
                  <el-button link size="small" :disabled="j === 0" aria-label="上移" @click="move(q.options, j, -1)"><IconChevronUp :size="16" /></el-button>
                  <el-button link size="small" :disabled="j === q.options.length - 1" aria-label="下移" @click="move(q.options, j, 1)"><IconChevronDown :size="16" /></el-button>
                  <el-button link size="small" type="danger" :disabled="q.options.length <= 2" aria-label="删除选项" @click="q.options.splice(j, 1)"><IconX :size="16" /></el-button>
                </span>
                <span v-else />
              </div>
              <el-button v-if="!optRo(q)" size="small" class="addopt" :disabled="q.options.length >= MAX_OPTIONS" @click="addOption(q)">
                <IconPlus :size="14" />{{ q.questionType === 'MATRIX' ? '新增一行' : '新增选项' }}（{{ q.options.length }} / {{ MAX_OPTIONS }}）
              </el-button>
            </div>
            <ul v-if="showIssues && issuesOf(i).length" class="qissues">
              <li v-for="(it, k) in issuesOf(i)" :key="k" :class="{ w: it.warn }">{{ it.msg }}</li>
            </ul>
          </div>
        </div>

        <div v-if="!readonly" class="card addq">
          <div class="card__bd row">
            <span class="lbl">{{ v3 ? '新增小题' : '新增题目' }}</span>
            <template v-if="!atLimit && unusedFields.length">
              <el-button v-for="f in unusedFields" :key="f.field" size="small" @click="addQuestion(f.field)"><IconPlus :size="14" />{{ f.label }}</el-button>
            </template>
            <span v-else class="t-xs">{{ atLimit ? (v3 ? `已达 ${MAX_ROWS} 行小题上限` : `已达 ${MAX_QUESTIONS} 题上限`) : '画像字段均已使用' }}</span>
          </div>
        </div>
      </div>

      <aside class="right">
        <div class="sticky">
          <div class="pv-t">求职者端预览 <small>点选不保存</small></div>
          <QuizPreview :questions="preview" />
          <div v-if="!readonly" class="vsum">
            <span v-if="errors.length" class="status-tag status-tag--danger">{{ errors.length }} 处错误</span>
            <span v-if="warns.length" class="status-tag status-tag--warning">{{ warns.length }} 条提示</span>
            <span v-if="!issues.length" class="status-tag status-tag--success">校验通过</span>
            <el-button v-if="issues.length" link size="small" type="primary" @click="showIssues = true">查看</el-button>
          </div>
        </div>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.ttl { display: flex; align-items: center; gap: var(--space-3); flex-wrap: wrap; }
/* 操作条定高（按钮一行、原因最多两行），被拒原因出现时不推动下面的内容；右侧预览吸在它下面 */
.editor { --op-bar-h: calc(2 * var(--space-3) + 2lh); }
.op-bar { font-size: var(--font-size-aux); line-height: 1.6; }
.hd-acts { display: flex; gap: var(--space-2); flex: none; }
.hd-acts .el-button + .el-button { margin-left: 0; }
.op-bar { position: sticky; top: var(--layout-top-height); z-index: 10; display: flex; align-items: center; gap: var(--space-4); height: var(--op-bar-h); padding: 0 var(--space-4); margin-bottom: var(--space-gap); }
.op-why { flex: 1; min-width: 0; line-height: 1.6; }
.op-acts { display: flex; gap: var(--space-2); flex: none; }
.op-acts .el-button + .el-button { margin-left: 0; }
.loading-box { height: 320px; }
.layout { display: grid; grid-template-columns: minmax(0, 1fr) 352px; gap: var(--space-gap); align-items: start; }
/* 1280 宽也保持左表单、右预览两栏，预览缩到 320 */
@media (max-width: 1280px) { .layout { grid-template-columns: minmax(0, 1fr) 320px; } }
.left { display: grid; gap: var(--space-3); min-width: 0; }
.sticky { position: sticky; top: calc(var(--layout-top-height) + var(--op-bar-h) + var(--space-gap)); }
.row { display: flex; align-items: center; gap: var(--space-3); flex-wrap: wrap; }
.spacer { flex: 1; }
.lbl { font-size: var(--font-size-aux); color: var(--text-2); font-weight: var(--font-weight-medium); }
.name-in { max-width: 360px; }
.meta .card__bd { padding: var(--space-3) var(--space-4); }
.issues { margin: var(--space-1) 0 0; padding-left: 18px; line-height: 1.8; }
.issues li.w, .qissues li.w { color: var(--warning-text); }
.qcard.bad { border-color: var(--danger-text); }
.qhd { display: flex; align-items: center; gap: var(--space-2); }
.qn { font-size: var(--font-size-section); font-weight: var(--font-weight-semibold); color: var(--text-1); }
.qops { display: flex; gap: var(--space-1); }
.qops .el-button + .el-button { margin-left: 0; }
.frow { display: flex; gap: var(--space-4); flex-wrap: wrap; }
.frow :deep(.el-form-item) { margin-bottom: var(--space-3); }
.w-type { width: 120px; }
.w-field { width: 230px; }
.fdesc { margin: calc(-1 * var(--space-2)) 0 var(--space-3) 76px; }
.opts { margin-top: var(--space-1); border: 1px solid var(--border); border-radius: var(--radius-control); padding: var(--space-2) var(--space-3) var(--space-3); background: var(--bg-fill); }
.orow { display: grid; gap: var(--space-2); align-items: center; padding: var(--space-1) 0; }
/* 编码列：旧题库是 A–H 一个字母；题库 v3 的编码和画像值一样（如 WITHIN_30MIN），列放宽 */
.opts { --code-w: 64px; }
.opts.v3 { --code-w: 132px; }
.orow.k-enum, .orow.k-number, .orow.k-input, .orow.k-area { grid-template-columns: var(--code-w) minmax(140px, 2fr) minmax(72px, 1fr) minmax(130px, 1.4fr) 64px 84px; }
.orow.k-range { grid-template-columns: var(--code-w) minmax(140px, 2fr) minmax(72px, 1fr) 110px 110px 0 84px; }
.orow.k-salary { grid-template-columns: var(--code-w) minmax(110px, 2fr) minmax(56px, 1fr) minmax(110px, 1.2fr) 88px 88px 84px; }
.orow.k-job { grid-template-columns: minmax(170px, 1.4fr) minmax(140px, 2fr) minmax(72px, 1fr) 84px; }
.w-group { width: 96px; }
.w-pick { width: 128px; }
.w-codes { width: 240px; }
.showif { display: flex; flex-wrap: wrap; gap: var(--space-2); }
.area-note { margin: var(--space-1) 0 0; }
.fu { margin-top: var(--space-2); }
.fu-t { display: flex; flex-wrap: wrap; align-items: baseline; gap: var(--space-2); font-size: var(--font-size-min); font-weight: var(--font-weight-medium); color: var(--text-2); padding-bottom: var(--space-1); }
.fu-row { display: grid; grid-template-columns: minmax(150px, 1fr) minmax(160px, 2fr) 24px; gap: var(--space-2); align-items: center; padding: var(--space-1) 0; }
.ohd { font-size: var(--font-size-min); color: var(--text-2); font-weight: var(--font-weight-medium); padding-bottom: var(--space-1); }
/* 下拉选项：左边中文名，右边编码 */
.opt-l { margin-right: var(--space-3); }
.opt-c { float: right; font-size: var(--font-size-min); color: var(--text-3); }
.orow :deep(.el-input-number) { width: 100%; }
.cc { display: flex; justify-content: center; }
.oops { display: flex; justify-content: flex-end; }
/* 上移、下移、删除图标的点击区补到 24 */
.oops .el-button { min-width: 24px; min-height: 24px; }
.oops .el-button + .el-button { margin-left: var(--space-1); }
.addopt { margin-top: var(--space-2); }
.orow.k-matrix { grid-template-columns: var(--code-w) minmax(140px, 2fr) minmax(72px, 1fr) minmax(130px, 1.4fr) 64px 84px; }
.nconf .frow :deep(.el-form-item) { margin-bottom: var(--space-2); }
.mconf { padding-bottom: var(--space-2); margin-bottom: var(--space-2); border-bottom: 1px solid var(--divider); }
.mconf :deep(.el-form-item) { margin-bottom: var(--space-1); }
.w-unit { width: 96px; }
.addopt svg, .addq .el-button svg { margin-right: var(--space-1); }
.qissues { margin: var(--space-3) 0 0; padding-left: 18px; font-size: var(--font-size-min); color: var(--danger-text); line-height: 1.8; }
.addq .card__bd { padding: var(--space-3) var(--space-4); }
.addq .el-button + .el-button { margin-left: 0; }
.pv-t { display: flex; align-items: baseline; gap: var(--space-2); margin-bottom: var(--space-3); font-size: var(--font-size-section); font-weight: var(--font-weight-semibold); color: var(--text-1); }
.pv-t small { font-size: var(--font-size-min); font-weight: var(--font-weight-regular); color: var(--text-3); }
.vsum { display: flex; align-items: center; justify-content: center; gap: var(--space-2); margin-top: var(--space-3); }
</style>
