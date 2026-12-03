<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { errorMessage, opsApi, type EngineVersion } from '@shitu/api-client'
import { IconInbox, IconInfo, IconPlus, IconTriangleExclamationPoint } from '@shitu/ui-icons'
import StatusTag from '@/components/StatusTag.vue'
import { confirmInBox, isBlocked, isNetwork } from '@/composables/boxSubmit'
import { confirmAction } from '@/composables/useRemark'
import { ENGINE_PUBLISH_ROLES } from '@/router/menu'
import { useAuthStore } from '@/stores/auth'
import { fmtDateTime, fmtOperator } from '@/utils/format'
import { DEFAULTS, FACTORS, diff, normalize, toPayload, validate, weightSum, type EngineConfig } from './engineMeta'

/** P-13 匹配引擎参数：版本化（草稿 → 发布，可回滚），结构化编辑 + 与生效版本对比 */
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const canPublish = computed(() => auth.hasAnyRole(ENGINE_PUBLISH_ROLES))

const versions = shallowRef<EngineVersion[]>([])
const loaded = ref(false)
const loading = ref(false)
const error = ref('')
const offline = ref(false)
const active = computed(() => versions.value.find((v) => v.status === 'ACTIVE') ?? null)
const draft = computed(() => versions.value.find((v) => v.status === 'DRAFT') ?? null)

const current = shallowRef<EngineVersion | null>(null)
const form = ref<EngineConfig | null>(null)
const saved = ref('')
const saving = ref(false)
const acting = ref(false)
/** 保存 / 发布 / 回滚被后端业务拒绝的原因：留在操作条下面，被拒的按钮置灰（断网只弹提示） */
const saveWhy = ref('')
const publishWhy = ref('')
const deleteWhy = ref('')

const readonly = computed(() => current.value?.status !== 'DRAFT')
const snapshot = () => (form.value ? JSON.stringify(toPayload(form.value)) : '')
const dirty = computed(() => !readonly.value && !!form.value && snapshot() !== saved.value)
// 改了内容就重新放开「保存草稿」
watch(() => (form.value ? snapshot() : ''), () => (saveWhy.value = ''))

async function loadList(): Promise<boolean> {
  loading.value = true
  error.value = ''
  offline.value = false
  try {
    versions.value = await opsApi.engineVersions()
    loaded.value = true
    return true
  } catch (e) {
    error.value = errorMessage(e, '加载失败，请稍后重试')
    offline.value = isNetwork(e)
    if (!loaded.value) versions.value = []
    else ElMessage.error(error.value)
    return false
  } finally {
    loading.value = false
  }
}

function show(v: EngineVersion) {
  current.value = v
  form.value = normalize(v.config)
  saved.value = snapshot()
  saveWhy.value = ''
  publishWhy.value = ''
  deleteWhy.value = ''
  if (route.query.v !== String(v.versionId)) void router.replace({ query: { v: String(v.versionId) } })
}

async function select(id: number) {
  if (current.value?.versionId === id) return
  if (dirty.value && !(await confirmAction('放弃修改', '当前草稿有未保存的修改，切换版本将丢失这些修改。确定切换？', true))) return
  try {
    show(await opsApi.engineVersion(id))
  } catch (e) {
    ElMessage.error(errorMessage(e))
  }
}

/** 首次进入和「重新加载」：拉版本列表，按地址里的 v、草稿、生效版本的顺序选一个 */
async function init() {
  if (!(await loadList())) return
  const want = Number(route.query.v)
  const pick = versions.value.find((v) => v.versionId === want) ?? draft.value ?? active.value ?? versions.value[0]
  if (pick) show(pick)
}
onMounted(init)

// ---------- 草稿：新建 / 保存 / 删除
async function createDraft() {
  if (draft.value) return select(draft.value.versionId)
  acting.value = true
  try {
    const d = await opsApi.engineDraft()
    ElMessage.success(`已从生效版本复制草稿 v${d.versionId}`)
    await loadList()
    show(d)
  } catch (e) {
    ElMessage.error(errorMessage(e))
  } finally {
    acting.value = false
  }
}

const localErrors = computed(() => (form.value && !readonly.value ? validate(form.value) : []))

async function save(): Promise<boolean> {
  if (!form.value || !current.value) return false
  if (localErrors.value.length) {
    ElMessage.error(localErrors.value[0])
    return false
  }
  saving.value = true
  try {
    const v = await opsApi.engineUpdate(current.value.versionId, toPayload(form.value))
    ElMessage.success('草稿已保存')
    current.value = v
    form.value = normalize(v.config)
    saved.value = snapshot()
    await loadList()
    return true
  } catch (e) {
    // 先复位提交中再弹提示
    saving.value = false
    ElMessage.error(errorMessage(e, '保存失败'))
    // 后端的校验文案原样留在操作条上
    if (isBlocked(e)) saveWhy.value = errorMessage(e)
    return false
  } finally {
    saving.value = false
  }
}

function discard() {
  if (current.value) show(current.value)
}

async function remove(v: EngineVersion) {
  const ok = await confirmInBox({
    title: '删除草稿',
    text: `确定删除草稿 v${v.versionId}？删除后不可恢复。`,
    action: '删除',
    danger: true,
    api: async () => {
      acting.value = true
      try {
        await opsApi.engineDelete(v.versionId)
      } finally {
        acting.value = false
      }
    },
    onBlocked: (why) => (deleteWhy.value = why),
  })
  if (!ok) return
  ElMessage.success('草稿已删除')
  saved.value = snapshot() // 避免离开提示
  await loadList()
  const next = active.value ?? versions.value[0]
  if (next) show(next)
  else current.value = form.value = null
}

async function publish(v: EngineVersion) {
  if (v.status === 'DRAFT' && current.value?.versionId === v.versionId && dirty.value) {
    if (!(await save())) return
  }
  const rollback = v.status === 'ARCHIVED'
  const changes = active.value ? diff(normalize(active.value.config), normalize(v.config)).length : 0
  const out: { v: EngineVersion | null } = { v: null }
  const ok = await confirmInBox({
    title: rollback ? '回滚引擎参数' : '发布引擎参数',
    text: `${rollback ? '回滚至' : '发布'} v${v.versionId}（相对当前生效版本 ${changes} 项变化）后，将立即影响全平台的匹配打分、岗位权重与展示结果。${active.value ? `当前生效版本 v${active.value.versionId} 将被归档。` : ''}确定继续？`,
    action: rollback ? '回滚' : '发布',
    danger: true,
    api: async () => {
      acting.value = true
      try {
        out.v = await opsApi.enginePublish(v.versionId)
      } finally {
        acting.value = false
      }
    },
    onBlocked: (why) => (publishWhy.value = why),
  })
  const done = out.v
  if (!ok || !done) return
  ElMessage.success(rollback ? `已回滚至 v${done.versionId}` : `v${done.versionId} 已发布生效`)
  await loadList()
  show(done)
}

/** 对比：滚到「与生效版本的差异」 */
const diffCard = ref<HTMLElement>()
function compare() {
  diffCard.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

/** 固定操作条「保存草稿 / 对比 / 发布 / 回滚」：按钮一直在，不能用时置灰，原因写在操作条里 */
const isActive = computed(() => !!current.value && current.value.versionId === active.value?.versionId)
const canCompare = computed(() => !!active.value && !!current.value && !isActive.value)
/** 操作条里置灰的按钮为什么不能点（规范「本来就不能做的操作直接置灰写原因」），每个置灰都写到 */
const barHint = computed(() => {
  if (!loaded.value) return loading.value ? '版本加载中…' : '版本没有加载出来，重新加载后再操作'
  const c = current.value
  if (!c) return versions.value.length ? '在左边的版本列表里选一个版本' : '还没有版本，先新建草稿'
  const r: string[] = []
  if (c.status === 'ACTIVE') r.push('生效版本只读：如需调整请新建草稿')
  else if (c.status === 'ARCHIVED') r.push('归档版本只读，不能保存或发布')
  else if (!dirty.value) r.push('草稿没有未保存的修改，不用保存')
  if (!active.value) r.push('还没有生效版本，没有可对比的')
  else if (isActive.value) r.push('正在看的就是生效版本，不用对比')
  if (c.status !== 'ARCHIVED') r.push('回滚只针对归档版本')
  if (!canPublish.value) r.push('发布、回滚需超级管理员操作')
  return r.join('；')
})
const draftState = computed(() => {
  if (!loaded.value) return '—'
  const d = draft.value
  if (!d) return '无草稿'
  if (current.value?.versionId === d.versionId && dirty.value) return `v${d.versionId} 有未保存的修改`
  return `v${d.versionId} 已保存，待发布`
})

// ---------- 分档编辑
function addTier(list: { [k: string]: number | null }[], key: string, template: Record<string, number | null>) {
  // 插在「以上」档之前；新上限 = 前一档上限 + 10
  const prev = list.length >= 2 ? list[list.length - 2][key] : null
  list.splice(Math.max(0, list.length - 1), 0, { ...template, [key]: (prev ?? 0) + 10 })
}
function addDecay() {
  if (form.value) addTier(form.value.decay as never, 'maxDays', { maxDays: null, factor: 0.5 })
}
function addCredit() {
  if (!form.value) return
  const used = new Set(form.value.credit.map((t) => t.minScore))
  let s = 50
  while (used.has(s) && s < 100) s += 5
  form.value.credit.push({ minScore: s, factor: 1 })
  form.value.credit.sort((a, b) => b.minScore - a.minScore)
}
function sortCredit() {
  form.value?.credit.sort((a, b) => b.minScore - a.minScore)
}
type Optional = 'lowConversion' | 'penalty' | 'quota' | 'newJobBoost'
function toggle(key: Optional, on: boolean) {
  if (!form.value) return
  ;(form.value as unknown as Record<Optional, unknown>)[key] = on ? { ...DEFAULTS[key] } : null
}

const sum = computed(() => (form.value ? weightSum(form.value.factorWeights) : 0))
const changes = computed(() => {
  if (!form.value || !active.value || current.value?.versionId === active.value.versionId) return []
  return diff(normalize(active.value.config), form.value)
})

// ---------- 未保存提示
onBeforeRouteLeave(async () => {
  if (!dirty.value) return true
  return confirmAction('放弃修改', '当前草稿有未保存的修改，离开将丢失这些修改。确定离开？', true)
})
function beforeUnload(e: BeforeUnloadEvent) {
  if (dirty.value) e.preventDefault()
}
onMounted(() => window.addEventListener('beforeunload', beforeUnload))
onBeforeUnmount(() => window.removeEventListener('beforeunload', beforeUnload))
</script>

<template>
  <div :class="{ ro: readonly }">
    <div class="page-hd">
      <div>
        <h2>匹配引擎参数</h2>
        <p>六项打分的满分、展示线与三档匹配度、每个项目最多几个、运营微调分值，以及只用于停推的岗位权重 · 版本化：草稿 → 发布（仅超管），可回滚</p>
      </div>
      <div class="spacer" />
      <el-button :type="current?.status === 'DRAFT' ? 'default' : 'primary'" :loading="acting && !current" @click="createDraft">{{ draft ? '继续编辑草稿' : '新建草稿' }}</el-button>
    </div>

    <!-- 有版本的配置（第 11 类）：顶部信息条「当前生效版本 · 草稿状态」一直在、长表单往下滚时吸顶；
         保存草稿 / 对比 / 发布 / 回滚四个按钮位置固定，用不了时置灰，原因写在下面一行 -->
    <div class="card ver-bar">
      <div class="vb-row">
        <div class="vb-info">
          <span class="vb-k">当前生效版本</span>
          <b class="vb-v">{{ !loaded ? '—' : active ? `v${active.versionId}` : '暂无' }}</b>
          <span v-if="active?.publishedAt" class="t-xs">{{ fmtDateTime(active.publishedAt) }} 发布</span>
          <span class="vb-sep">·</span>
          <span class="vb-k">草稿状态</span>
          <b class="vb-v">{{ draftState }}</b>
        </div>
        <div class="vb-acts">
          <el-button class="btn-steady" type="primary" :loading="saving" :disabled="current?.status !== 'DRAFT' || !dirty || !!saveWhy" @click="save">保存草稿</el-button>
          <el-button class="btn-steady" :disabled="!canCompare" @click="compare">对比</el-button>
          <el-button class="btn-steady" :loading="acting && current?.status === 'DRAFT'" :disabled="current?.status !== 'DRAFT' || !canPublish || saving || !!publishWhy" @click="current && publish(current)">发布</el-button>
          <el-button class="btn-steady" :loading="acting && current?.status === 'ARCHIVED'" :disabled="current?.status !== 'ARCHIVED' || !canPublish || !!publishWhy" @click="current && publish(current)">回滚</el-button>
        </div>
      </div>
      <div class="vb-row vb-sub">
        <div class="vb-info">
          <span class="vb-k">正在查看</span>
          <b class="vb-v">{{ current ? `v${current.versionId}` : '—' }}</b>
          <StatusTag v-if="current" type="VersionStatus" :value="current.status" />
          <span v-if="dirty" class="status-tag status-tag--warning">未保存</span>
          <template v-if="current?.status === 'DRAFT'">
            <el-button link type="primary" :disabled="!dirty" @click="discard">撤销修改</el-button>
            <el-button link type="danger" :disabled="acting || saving || !!deleteWhy" @click="remove(current)">删除草稿</el-button>
          </template>
        </div>
        <span v-if="saveWhy || publishWhy || deleteWhy" class="blocked-why vb-why" role="alert">{{ saveWhy || publishWhy || deleteWhy }}</span>
        <span v-else class="t-xs vb-hint">{{ barHint }}</span>
      </div>
    </div>

    <div v-if="!loaded" v-loading="loading" class="card">
      <div v-if="loading" class="wait" />
      <div v-else class="state-box">
        <IconTriangleExclamationPoint :size="48" />
        <h4>引擎参数加载失败</h4>
        <p>{{ offline ? '请检查网络后重新加载' : error }}</p>
        <el-button type="primary" @click="init">重新加载</el-button>
      </div>
    </div>

    <div v-else-if="versions.length === 0" class="card">
      <div class="state-box">
        <IconInbox :size="48" />
        <h4>还没有引擎参数版本</h4>
        <p>新建草稿，调好参数后发布生效</p>
        <el-button type="primary" :loading="acting" @click="createDraft"><IconPlus :size="16" />新建草稿</el-button>
      </div>
    </div>

    <template v-else>
      <div class="layout">
        <div class="card side">
          <div class="card__hd"><h3>版本</h3><span v-if="!canPublish" class="t-xs">发布需超管</span></div>
          <div class="vlist">
            <button
              v-for="v in versions"
              :key="v.versionId"
              type="button"
              class="vitem"
              :class="{ on: current?.versionId === v.versionId }"
              @click="select(v.versionId)"
            >
              <div class="vrow">
                <b>v{{ v.versionId }}</b>
                <StatusTag type="VersionStatus" :value="v.status" />
              </div>
              <div class="t-xs">{{ fmtDateTime(v.publishedAt ?? v.createdAt) }}</div>
              <div class="t-xs">{{ v.publishedAt ? `${v.publishedBy ? `由${fmtOperator(v.publishedBy)}` : '已'}发布` : '创建，尚未发布' }}</div>
            </button>
          </div>
        </div>

        <div class="main">
          <div v-if="!current || !form" class="card">
            <div class="state-box"><IconInbox :size="48" /><h4>请选择版本</h4><p>在左边的版本列表里点一个版本查看参数</p></div>
          </div>
          <template v-else>
          <div v-if="localErrors.length" class="notice-bar notice-bar--warn gap">
            <IconTriangleExclamationPoint :size="16" class="notice-bar-i" />
            <div>
              <b>保存前需修正：</b>
              <ul class="errs"><li v-for="e in localErrors" :key="e">{{ e }}</li></ul>
            </div>
          </div>

          <div v-if="form.legacy" class="notice-bar notice-bar--warn gap">
            <IconTriangleExclamationPoint :size="16" class="notice-bar-i" />
            <span>
              <b>这是打分规则改版前的版本。</b>六项权重当时的含义是 工种 / 薪资 / 地域距离 / 班次 / 住宿 / 经验，下面按存储位置对应显示为
              工种 / 工资 / 通勤 / 班次体力 / 住宿 / 到岗；三档分界、每个项目最多几个、运营微调当时没有，显示的是系统默认值。
              {{ readonly ? '回滚到它会按现在的含义使用这些数字，回滚前请先确认。' : '保存后按现在的含义存。' }}
            </span>
          </div>

          <fieldset class="fs" :disabled="readonly">
            <!-- 六项打分满分 -->
            <div class="card sec">
              <div class="card__hd">
                <h3>六项打分的满分</h3>
                <span class="sum" :class="sum === 100 ? 'ok' : 'bad'">合计 <b>{{ sum }}</b> / 100</span>
              </div>
              <div class="card__bd">
                <p class="t-xs sec-desc">每个候选岗位按这六项打分，加起来是匹配分（满分 100），再加减下面的运营微调。这里填每一项最多能得几分，六项之和必须是 100。</p>
                <div class="factors">
                  <div v-for="f in FACTORS" :key="f.key" class="factor">
                    <label>{{ f.label }}<small v-if="form.legacy">原 {{ f.legacyLabel }}</small></label>
                    <el-input-number v-model="form.factorWeights[f.key]" :min="0" :max="100" :step="1" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" />
                  </div>
                </div>
                <div class="wbar">
                  <i v-for="(f, i) in FACTORS" :key="f.key" :style="{ flex: form.factorWeights[f.key] || 0 }" :class="`c${i}`" :title="`${f.label} ${form.factorWeights[f.key]}`" />
                  <i v-if="sum < 100" class="gapw" :style="{ flex: 100 - sum }" />
                </div>
                <div class="chart-legend wlegend">
                  <span v-for="(f, k) in FACTORS" :key="f.key"><i :class="`c${k}`" />{{ f.label }}</span>
                </div>
                <dl class="fdesc">
                  <div v-for="f in FACTORS" :key="f.key"><dt>{{ f.label }}</dt><dd>{{ f.desc }}</dd></div>
                </dl>
              </div>
            </div>

            <!-- 展示线、三档、条数 -->
            <div class="card sec">
              <div class="card__hd"><h3>展示线与三档匹配度</h3></div>
              <div class="card__bd">
                <div class="fields">
                  <label>展示线（匹配分 ≥）<el-input-number v-model="form.displayThreshold" :min="0" :max="100" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /></label>
                  <label>匹配度较高（≥）<el-input-number v-model="form.levelHigh" :min="1" :max="100" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /></label>
                  <label>匹配度中等（≥）<el-input-number v-model="form.levelMedium" :min="0" :max="99" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /></label>
                </div>
                <p class="t-xs sec-desc">匹配分低于展示线的岗位不展示给求职者；一个达到展示线的都没有时，私域求职者转给人才经纪人，公域提示调整条件重新匹配。求职者看不到分数，只看到三档：达到「较高」线显示匹配度较高，达到「中等」线显示匹配度中等，其余显示匹配度一般（当前：≥ {{ form.levelHigh }} 较高，{{ form.levelMedium }}–{{ form.levelHigh - 1 }} 中等，&lt; {{ form.levelMedium }} 一般）。公司后台和中台仍显示分数。</p>
                <div class="fields">
                  <label>结果条数（1–20）<el-input-number v-model="form.resultCount" :min="1" :max="20" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /></label>
                  <label>每个项目最多几个（1–20）<el-input-number v-model="form.maxPerProject" :min="1" :max="20" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /></label>
                  <label>公域同公司上限（≤ 结果条数）<el-input-number v-model="form.maxPerCompanyPublic" :min="1" :max="form.resultCount" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /></label>
                </div>
                <p class="t-xs sec-desc">按匹配分从高到低取前几个展示。同一家公司的同一个项目最多出现「每个项目最多几个」个岗位，避免结果被一个项目占满；公域匹配时同一家公司最多出现「公域同公司上限」个。</p>
              </div>
            </div>

            <!-- 运营微调 -->
            <div class="card sec">
              <div class="card__hd"><h3>运营微调</h3><span class="t-xs">加减分合计不超过 ± {{ form.adjust.maxTotal }} 分</span></div>
              <div class="card__bd">
                <p class="t-xs sec-desc">在六项打分之外的小幅加减分，用来照顾急招、长挂岗位和诚信好的公司。各项加起来超过总分上限时按上限算，不能压过求职者自己的偏好分；每一项最多 5 分。</p>
                <div class="adj">
                  <div class="adj-row"><span class="adj-k">微调总分上限</span><label>± <el-input-number v-model="form.adjust.maxTotal" :min="0" :max="5" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /> 分（0–5）</label></div>
                  <div class="adj-row"><span class="adj-k">急招（剩余名额少）</span><label>剩余名额 1 到 <el-input-number v-model="form.adjust.lowQuotaMax" :min="0" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /> 个</label><label>加 <el-input-number v-model="form.adjust.lowQuotaBonus" :min="0" :max="5" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /> 分</label></div>
                  <div class="adj-row"><span class="adj-k">长挂岗位</span><label>挂岗超过 <el-input-number v-model="form.adjust.longPostDays" :min="0" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /> 天</label><label>加 <el-input-number v-model="form.adjust.longPostBonus" :min="0" :max="5" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /> 分</label></div>
                  <div class="adj-row"><span class="adj-k">公司诚信分高</span><label>诚信分 ≥ <el-input-number v-model="form.adjust.highCreditMin" :min="0" :max="100" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /></label><label>加 <el-input-number v-model="form.adjust.highCreditBonus" :min="0" :max="5" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /> 分</label></div>
                  <div class="adj-row"><span class="adj-k">公司诚信分低</span><label>诚信分 &lt; <el-input-number v-model="form.adjust.lowCreditBelow" :min="0" :max="100" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /></label><label>减 <el-input-number v-model="form.adjust.lowCreditPenalty" :min="0" :max="5" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /> 分</label></div>
                  <div class="adj-row"><span class="adj-k">公司诚信分过低</span><label>诚信分 &lt; <el-input-number v-model="form.adjust.creditBlockBelow" :min="0" :max="100" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /></label><span class="adj-t">该公司的岗位不进推荐</span></div>
                  <div class="adj-row"><span class="adj-k">岗位没有投诉</span><label>核实属实的投诉 0 次</label><label>加 <el-input-number v-model="form.adjust.noComplaintBonus" :min="0" :max="5" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /> 分</label></div>
                  <div class="adj-row"><span class="adj-k">岗位有投诉</span><label>核实属实的投诉 1 次以上、还没到下面的次数</label><label>减 <el-input-number v-model="form.adjust.complaintPenalty" :min="0" :max="5" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /> 分</label></div>
                  <div class="adj-row"><span class="adj-k">岗位投诉多</span><label>核实属实的投诉 ≥ <el-input-number v-model="form.adjust.complaintBlockAt" :min="1" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /> 次</label><span class="adj-t">该岗位不进推荐</span></div>
                </div>
              </div>
            </div>

            <div class="notice-bar gap">
              <IconInfo :size="16" class="notice-bar-i" />
              <span><b>下面是岗位权重的参数。</b>岗位权重不再参与排序，只用来停推：权重算出来 ≤ 0 的岗位（例如三级处罚系数设为 0）不进推荐，其余系数大小不影响匹配分。</span>
            </div>

            <div class="grid g-2">

              <!-- 挂岗衰减 -->
              <div class="card sec">
                <div class="card__hd"><h3>挂岗天数衰减</h3><el-button v-if="!readonly" size="small" link type="primary" @click="addDecay">+ 添加一档</el-button></div>
                <div class="card__bd">
                  <table class="tiers">
                    <thead><tr><th>挂岗 ≤ (天)</th><th>系数 0–1</th><th /></tr></thead>
                    <tbody>
                      <tr v-for="(t, i) in form.decay" :key="i">
                        <td>
                          <span v-if="i === form.decay.length - 1" class="above">以上（不限）</span>
                          <el-input-number v-else :model-value="t.maxDays ?? undefined" @update:model-value="(v: number | undefined) => (t.maxDays = v ?? null)" :min="1" :step="1" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" />
                        </td>
                        <td><el-input-number v-model="t.factor" :min="0" :max="1" :step="0.05" :precision="2" :disabled="readonly" :controls="!readonly" controls-position="right" /></td>
                        <td><el-button v-if="!readonly && form.decay.length > 1" link size="small" type="danger" @click="form.decay.splice(i, 1)">删除</el-button></td>
                      </tr>
                    </tbody>
                  </table>
                  <div class="row-opt">
                    <el-checkbox v-model="form.resetDecayOnHire" :disabled="readonly">有人入职后重置衰减计时</el-checkbox>
                  </div>
                </div>
              </div>

              <!-- 低转化 -->
              <div class="card sec">
                <div class="card__hd">
                  <h3>低转化降权</h3>
                  <el-switch :model-value="form.lowConversion != null" :disabled="readonly" @update:model-value="(v: string | number | boolean) => toggle('lowConversion', !!v)" />
                </div>
                <div class="card__bd">
                  <template v-if="form.lowConversion">
                    <div class="fields">
                      <label>挂岗满（天）<el-input-number v-model="form.lowConversion.minPostedDays" :min="0" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /></label>
                      <label>且转化率 ≤<el-input-number v-model="form.lowConversion.maxConversionRate" :min="0" :max="1" :step="0.01" :precision="2" :disabled="readonly" :controls="!readonly" controls-position="right" /></label>
                      <label>乘以系数<el-input-number v-model="form.lowConversion.factor" :min="0" :max="1" :step="0.05" :precision="2" :disabled="readonly" :controls="!readonly" controls-position="right" /></label>
                    </div>
                    <div class="fields">
                      <label>与挂岗衰减合并方式
                        <el-radio-group v-model="form.combineDecayAndConversion" size="small" :disabled="readonly">
                          <el-radio-button value="MIN">取较小值</el-radio-button>
                          <el-radio-button value="MULTIPLY">相乘</el-radio-button>
                        </el-radio-group>
                      </label>
                    </div>
                  </template>
                  <div v-else class="t-xs">未启用：不按转化率降权</div>
                </div>
              </div>

              <!-- 诚信分档 -->
              <div class="card sec">
                <div class="card__hd"><h3>诚信分系数</h3><el-button v-if="!readonly" size="small" link type="primary" @click="addCredit">+ 添加一档</el-button></div>
                <div class="card__bd">
                  <table class="tiers">
                    <thead><tr><th>诚信分 ≥</th><th>系数 0–2</th><th /></tr></thead>
                    <tbody>
                      <tr v-for="(t, i) in form.credit" :key="i">
                        <td><el-input-number v-model="t.minScore" :min="0" :max="100" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" @blur="sortCredit" /></td>
                        <td><el-input-number v-model="t.factor" :min="0" :max="2" :step="0.05" :precision="2" :disabled="readonly" :controls="!readonly" controls-position="right" /></td>
                        <td><el-button v-if="!readonly && form.credit.length > 1" link size="small" type="danger" @click="form.credit.splice(i, 1)">删除</el-button></td>
                      </tr>
                    </tbody>
                  </table>
                  <div class="t-xs">从高到低匹配第一档；必须包含 0 分档兜底</div>
                </div>
              </div>

              <!-- 处罚 / 名额 / 新岗 -->
              <div class="card sec">
                <div class="card__hd">
                  <h3>处罚系数</h3>
                  <el-switch :model-value="form.penalty != null" :disabled="readonly" @update:model-value="(v: string | number | boolean) => toggle('penalty', !!v)" />
                </div>
                <div class="card__bd">
                  <div v-if="form.penalty" class="fields">
                    <label>二级（限流）<el-input-number v-model="form.penalty.level2" :min="0" :max="1" :step="0.05" :precision="2" :disabled="readonly" :controls="!readonly" controls-position="right" /></label>
                    <label>三级（封禁）<el-input-number v-model="form.penalty.level3" :min="0" :max="1" :step="0.05" :precision="2" :disabled="readonly" :controls="!readonly" controls-position="right" /></label>
                  </div>
                  <div v-else class="t-xs">未启用：处罚不影响匹配权重</div>
                </div>
              </div>

              <div class="card sec">
                <div class="card__hd">
                  <h3>名额将满 · 新岗加权</h3>
                </div>
                <div class="card__bd">
                  <div class="fields">
                    <el-switch :model-value="form.quota != null" :disabled="readonly" active-text="名额将满降权" @update:model-value="(v: string | number | boolean) => toggle('quota', !!v)" />
                  </div>
                  <div v-if="form.quota" class="fields">
                    <label>剩余名额 ≤<el-input-number v-model="form.quota.lowRemaining" :min="0" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /></label>
                    <label>乘以系数<el-input-number v-model="form.quota.factor" :min="0" :max="1" :step="0.05" :precision="2" :disabled="readonly" :controls="!readonly" controls-position="right" /></label>
                  </div>
                  <div class="fields">
                    <el-switch :model-value="form.newJobBoost != null" :disabled="readonly" active-text="新岗位加权" @update:model-value="(v: string | number | boolean) => toggle('newJobBoost', !!v)" />
                  </div>
                  <div v-if="form.newJobBoost" class="fields">
                    <label>上架 ≤（天）<el-input-number v-model="form.newJobBoost.maxDays" :min="0" :precision="0" :disabled="readonly" :controls="!readonly" controls-position="right" /></label>
                    <label>乘以系数<el-input-number v-model="form.newJobBoost.factor" :min="0" :max="2" :step="0.05" :precision="2" :disabled="readonly" :controls="!readonly" controls-position="right" /></label>
                  </div>
                </div>
              </div>
            </div>

          </fieldset>

          <!-- 与生效版本对比（操作条上的「对比」滚到这里） -->
          <div v-if="active && current.versionId !== active.versionId" ref="diffCard" class="card sec diff">
            <div class="card__hd">
              <h3>与生效版本 v{{ active.versionId }} 的差异</h3>
              <span class="t-xs">{{ changes.length }} 项{{ dirty ? '（含未保存修改）' : '' }}</span>
            </div>
            <div v-if="changes.length === 0" class="state-box"><IconInbox :size="48" /><h4>与生效版本完全一致</h4><p>改动参数后，这里逐项列出和生效版本的差别</p></div>
            <el-table v-else :data="changes" class="ops-table tbl-48" row-key="path">
              <el-table-column label="参数" min-width="220"><template #default="{ row }">{{ row.label }}</template></el-table-column>
              <el-table-column label="生效版本" width="160"><template #default="{ row }"><span class="dim">{{ row.before }}</span></template></el-table-column>
              <el-table-column label="本版本" width="160"><template #default="{ row }"><span class="strong">{{ row.after }}</span></template></el-table-column>
            </el-table>
          </div>
          </template>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.wait { height: 320px; }
.ver-bar { position: sticky; top: var(--layout-top-height); z-index: 10; padding: var(--space-3) var(--space-4); margin-bottom: var(--space-gap); }
.vb-row { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); flex-wrap: wrap; }
.vb-sub { margin-top: var(--space-3); padding-top: var(--space-3); border-top: 1px solid var(--divider); }
.vb-info { display: flex; align-items: center; gap: var(--space-2); flex-wrap: wrap; font-size: var(--font-size-aux); min-width: 0; }
.vb-info .el-button { margin-left: var(--space-2); }
.vb-k { color: var(--text-2); }
.vb-v { color: var(--text-1); font-weight: var(--font-weight-semibold); }
.vb-sep { color: var(--text-3); margin: 0 var(--space-2); }
/* 四个按钮固定在操作条右侧，同一顺序，不能用时只置灰不隐藏 */
.vb-acts { display: flex; gap: var(--space-2); margin-left: auto; }
.vb-acts .el-button + .el-button { margin-left: 0; }
.vb-why, .vb-hint { text-align: right; }
.layout { display: grid; grid-template-columns: 200px minmax(0, 1fr); gap: var(--space-gap); align-items: start; }
.vlist { padding: var(--space-2); }
.vitem { display: block; width: 100%; text-align: left; padding: var(--space-2) var(--space-3); border: 1px solid transparent; border-radius: var(--radius-control); background: transparent; cursor: pointer; font-family: inherit; margin-bottom: var(--space-1); }
.vitem:hover { background: var(--bg-hover); }
.vitem.on { border-color: var(--primary-line); background: var(--primary-bg); }
.vrow { display: flex; align-items: center; justify-content: space-between; margin-bottom: var(--space-1); }
.vrow b { color: var(--text-1); font-size: var(--font-size-aux); font-weight: var(--font-weight-semibold); }
.main { min-width: 0; }
.gap { margin-bottom: var(--space-3); }
.errs { margin: var(--space-1) 0 0; padding-left: 18px; }
.fs { border: 0; margin: 0; padding: 0; min-width: 0; }
.sec { margin-bottom: var(--space-3); }
.grid.g-2 { gap: var(--space-3); margin-bottom: var(--space-3); }
.grid.g-2 .sec { margin-bottom: 0; }
.sum { font-size: var(--font-size-aux); color: var(--text-2); }
.sum b { font-variant-numeric: tabular-nums; }
.sum.ok b { color: var(--success-text); }
.sum.bad { color: var(--danger-text); font-weight: var(--font-weight-semibold); }
.factors { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: var(--space-3); }
@media (max-width: 1280px) { .factors { grid-template-columns: repeat(3, minmax(0, 1fr)); } }
.factor label { display: block; font-size: var(--font-size-min); color: var(--text-2); margin-bottom: var(--space-1); }
.factor label small { margin-left: var(--space-1); color: var(--text-3); }
.sec-desc { margin: 0 0 var(--space-3); line-height: 1.7; }
.fields + .sec-desc { margin-top: var(--space-1); }
.sec-desc:last-child { margin-bottom: 0; }
/* 六项怎么给分：左边名字，右边说明 */
.fdesc { margin: var(--space-3) 0 0; display: grid; gap: var(--space-1); font-size: var(--font-size-min); line-height: 1.7; }
.fdesc > div { display: grid; grid-template-columns: 64px minmax(0, 1fr); gap: var(--space-2); }
.fdesc dt { color: var(--text-1); font-weight: var(--font-weight-medium); }
.fdesc dd { margin: 0; color: var(--text-2); }
/* 运营微调：一行一项，「什么情况 → 加减几分」 */
.adj { display: grid; gap: var(--space-2); }
.adj-row { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2) var(--space-4); font-size: var(--font-size-aux); color: var(--text-2); }
.adj-k { flex: none; width: 128px; color: var(--text-1); font-weight: var(--font-weight-medium); }
.adj-row label { display: flex; align-items: center; gap: var(--space-2); }
.adj-row :deep(.el-input-number) { width: 110px; }
.adj-t { color: var(--text-2); }
.factor :deep(.el-input-number) { width: 100%; }
/* 权重占比条：六个因子用图表分类色 --chart-1…6，不足 100 的部分用浅危险底斜纹 */
.wbar { display: flex; height: 8px; border-radius: var(--radius-tag); overflow: hidden; margin-top: var(--space-3); background: var(--bg-fill); }
.wbar i { display: block; min-width: 0; }
.wbar .c0, .wlegend .c0 { background: var(--chart-1); }
.wbar .c1, .wlegend .c1 { background: var(--chart-2); }
.wbar .c2, .wlegend .c2 { background: var(--chart-3); }
.wbar .c3, .wlegend .c3 { background: var(--chart-4); }
.wbar .c4, .wlegend .c4 { background: var(--chart-5); }
.wbar .c5, .wlegend .c5 { background: var(--chart-6); }
.wbar .gapw { background: repeating-linear-gradient(45deg, var(--danger-soft), var(--danger-soft) 4px, transparent 4px, transparent 8px); }
.wlegend { margin-top: var(--space-2); }
.tiers { width: 100%; border-collapse: collapse; font-size: var(--font-size-aux); }
.tiers th { text-align: left; font-weight: var(--font-weight-medium); color: var(--text-2); font-size: var(--font-size-min); padding: 0 var(--space-2) var(--space-2) 0; }
.tiers td { padding: var(--space-1) var(--space-2) var(--space-1) 0; }
.tiers :deep(.el-input-number) { width: 130px; }
.above { display: inline-block; width: 130px; color: var(--text-2); font-size: var(--font-size-min); }
.row-opt { margin-top: var(--space-2); }
.fields { display: flex; flex-wrap: wrap; gap: var(--space-3) var(--space-4); align-items: center; margin-bottom: var(--space-2); }
.fields label { display: flex; align-items: center; gap: var(--space-2); font-size: var(--font-size-aux); color: var(--text-2); }
.fields :deep(.el-input-number) { width: 130px; }
/* 复选框选中后文字不变色 */
:deep(.el-checkbox__input.is-checked + .el-checkbox__label) { color: var(--text-1); }
/* 只读版本：数值用一级文字色（Element 置灰的浅灰字在灰底上只有约 2:1） */
.ro :deep(.el-input.is-disabled .el-input__inner) { color: var(--text-1); -webkit-text-fill-color: var(--text-1); }
</style>
