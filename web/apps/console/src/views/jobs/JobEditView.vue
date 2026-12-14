<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import {
  errorMessage,
  isApiError,
  tenantApi,
  useDict,
  type DormType,
  type JobRequest,
  type JobType,
  type JobView,
  type LatestArrival,
  type MealType,
  type OvertimeReq,
  type PayFrequency,
  type PhysicalLevel,
  type ProjectView,
  type SalaryPart,
  type ShiftType,
  type StandType,
} from '@shitu/api-client'
import { IconCircleExclamationPoint, IconInfo, IconTriangleExclamationPoint } from '@shitu/ui-icons'
import DictTag from '@/components/DictTag.vue'
import { boxSubmit, isBlocked } from '@/composables/boxSubmit'
import { useMeStore } from '@/stores/me'
import { salaryRange } from '@/utils/format'
import { AGE_MAX, AGE_MIN, MAX_JOB_TAGS, hasDorm, missingTagFields } from './jobTags'

/**
 * T-302 创建 / 编辑岗位（原型 v-job-edit）。提交即进入平台审核。
 * D-65：工种多选 + 结构化标签（发薪方式、薪资构成、站坐、体力、加班、住宿、餐饮、最晚到岗、新手友好、培训）全部必填，
 * 缺一项前端先拦；后端 JOB_FIELD_INVALID 的文案原样显示。
 */
const route = useRoute()
const router = useRouter()
const meStore = useMeStore()
const { label, options } = useDict()

const jobId = computed(() => (typeof route.query.id === 'string' ? route.query.id : ''))
const isEdit = computed(() => !!jobId.value)
const job = ref<JobView | null>(null)
const projects = ref<ProjectView[]>([])
const loading = ref(false)
const loadError = ref('')
const saving = ref(false)
const formRef = ref<FormInstance>()

const DOC_SUGGEST = ['身份证原件', '身份证复印件 ×2', '银行卡', '1 寸白底照 ×2', '健康证', '毕业证']

interface JobForm {
  projectId: string
  title: string
  /** 工种标签，1–5 个，第一个是主工种 */
  jobTags: JobType[]
  factoryJob: boolean
  salaryMin: number | undefined
  salaryMax: number | undefined
  payFrequency: PayFrequency | ''
  salaryStructure: SalaryPart[]
  shiftType: ShiftType | ''
  standType: StandType | ''
  physicalLevel: PhysicalLevel | ''
  overtimeReq: OvertimeReq | ''
  dormType: DormType | ''
  dormRoomSize: number | undefined
  dormAircon: boolean
  dormPrivateBath: boolean
  mealType: MealType | ''
  latestArrival: LatestArrival | ''
  /** 没选过是 undefined（必须明确选一个） */
  newbieFriendly: boolean | undefined
  trainingProvided: boolean | undefined
  minWorkYears: number
  ageMin: number
  ageMax: number
  duties: string
  benefits: string
  requiredDocuments: string[]
  notes: string
  interviewAddress: string
  interviewTimeDesc: string
  quotaTotal: number
}

function blank(): JobForm {
  return {
    projectId: '',
    title: '',
    jobTags: [],
    factoryJob: true,
    salaryMin: undefined,
    salaryMax: undefined,
    payFrequency: '',
    salaryStructure: [],
    shiftType: '',
    standType: '',
    physicalLevel: '',
    overtimeReq: '',
    dormType: '',
    dormRoomSize: undefined,
    dormAircon: false,
    dormPrivateBath: false,
    mealType: '',
    latestArrival: '',
    newbieFriendly: undefined,
    trainingProvided: undefined,
    minWorkYears: 0,
    ageMin: AGE_MIN,
    ageMax: 45,
    duties: '',
    benefits: '',
    requiredDocuments: ['身份证原件'],
    notes: '',
    interviewAddress: '',
    interviewTimeDesc: '',
    quotaTotal: 10,
  }
}
const form = reactive<JobForm>(blank())

const clampAge = (n: number) => Math.min(AGE_MAX, Math.max(AGE_MIN, n))

function fill(j: JobView) {
  // 旧岗位只有主工种时，用它作为唯一的工种标签
  const tags = j.jobTags?.length ? [...j.jobTags] : j.jobType ? [j.jobType] : []
  Object.assign(form, {
    projectId: j.projectId,
    title: j.title,
    jobTags: tags,
    factoryJob: j.factoryJob,
    salaryMin: j.salaryMin,
    salaryMax: j.salaryMax,
    payFrequency: j.payFrequency ?? '',
    salaryStructure: [...(j.salaryStructure ?? [])],
    shiftType: j.shiftType,
    standType: j.standType ?? '',
    physicalLevel: j.physicalLevel ?? '',
    overtimeReq: j.overtimeReq ?? '',
    dormType: j.dormType ?? '',
    dormRoomSize: j.dormRoomSize,
    dormAircon: j.dormAircon ?? false,
    dormPrivateBath: j.dormPrivateBath ?? false,
    mealType: j.mealType ?? '',
    latestArrival: j.latestArrival ?? '',
    newbieFriendly: j.newbieFriendly ?? undefined,
    trainingProvided: j.trainingProvided ?? undefined,
    minWorkYears: j.minWorkYears ?? 0,
    ageMin: clampAge(j.ageMin),
    ageMax: clampAge(j.ageMax),
    duties: j.duties,
    benefits: j.benefits ?? '',
    requiredDocuments: [...(j.requiredDocuments ?? [])],
    notes: j.notes ?? '',
    interviewAddress: j.interviewAddress,
    interviewTimeDesc: j.interviewTimeDesc ?? '',
    quotaTotal: j.quotaTotal,
  } satisfies JobForm)
}

/** 旧岗位打开时还缺的标签（表单字段名 + 中文名）：页面顶部列出来，并把对应项标红 */
const missingOnLoad = ref<{ prop: string; name: string }[]>([])
/** 其中现在还没补上的（补一项少一项） */
const stillMissing = computed(() =>
  missingOnLoad.value.filter((m) => {
    const v = (form as unknown as Record<string, unknown>)[m.prop]
    return v == null || v === '' || (Array.isArray(v) && v.length === 0)
  }),
)
/** 旧岗位的年龄要求超出 18–60 时，已按范围改好，提醒核对 */
const ageAdjusted = ref(false)

async function init() {
  loading.value = true
  loadError.value = ''
  job.value = null
  missingOnLoad.value = []
  ageAdjusted.value = false
  // 新建：在发请求之前就清空表单。放到请求回来之后再清，会把这期间已经填的内容冲掉（网慢时出现过岗位名称被清空）
  if (!jobId.value) Object.assign(form, blank())
  try {
    const [ps, j] = await Promise.all([tenantApi.projects({ status: 'ACTIVE' }), jobId.value ? tenantApi.job(jobId.value) : Promise.resolve(null)])
    projects.value = ps
    if (j) {
      if (!j.allowedActions.includes('EDIT')) {
        ElMessage.warning(`当前状态（${label('JobStatus', j.status)}）不允许编辑`)
        router.replace('/pm/jobs')
        return
      }
      job.value = j
      fill(j)
      missingOnLoad.value = missingTagFields(j)
      ageAdjusted.value = j.ageMin < AGE_MIN || j.ageMax > AGE_MAX || j.ageMin > AGE_MAX || j.ageMax < AGE_MIN
      // 已结束项目不在 ACTIVE 列表里时补上，避免下拉显示 id
      if (!ps.some((p) => p.projectId === j.projectId)) {
        tenantApi.project(j.projectId).then((p) => (projects.value = [p, ...projects.value])).catch(() => undefined)
      }
    }
    formRef.value?.clearValidate()
    if (missingOnLoad.value.length) {
      await nextTick()
      formRef.value?.validateField(missingOnLoad.value.map((m) => m.prop)).catch(() => undefined)
    }
  } catch (e) {
    loadError.value = errorMessage(e, '加载失败')
  } finally {
    loading.value = false
  }
}
onMounted(init)
watch(jobId, init)

const project = computed(() => projects.value.find((p) => p.projectId === form.projectId))
const reauditWarn = computed(() => job.value && (job.value.status === 'RECRUITING' || job.value.status === 'PAUSED'))
const minQuota = computed(() => Math.max(1, job.value?.quotaOccupied ?? 1))
/** 住宿条件为「提供宿舍」（收费或不收费）时才填宿舍房型、设施 */
const dormOn = computed(() => hasDorm(form.dormType || undefined))

watch(
  () => form.projectId,
  (id, old) => {
    const p = projects.value.find((x) => x.projectId === id)
    if (p && old !== undefined && !form.interviewAddress) form.interviewAddress = p.address
  },
)
watch(dormOn, (v) => {
  if (!v) Object.assign(form, { dormRoomSize: undefined, dormAircon: false, dormPrivateBath: false })
})

// ---------------------------------------------------------------- 校验（与后端 JobService.validate 一致）
const pick = (message: string) => [{ required: true, message, trigger: 'change' }]
const yesNo = (message: string) => [{ required: true, type: 'boolean' as const, message, trigger: 'change' }]
const rules = computed<FormRules>(() => ({
  title: [
    { required: true, message: '请填写岗位名称', trigger: 'blur' },
    { max: 64, message: '岗位名称 64 字以内', trigger: 'blur' },
  ],
  projectId: [{ required: true, message: '请选择所属项目', trigger: 'change' }],
  jobTags: [
    { required: true, type: 'array', min: 1, message: '请选择工种（至少 1 个）', trigger: 'change' },
    { type: 'array', max: MAX_JOB_TAGS, message: `工种最多选 ${MAX_JOB_TAGS} 个`, trigger: 'change' },
  ],
  salaryMin: [{ required: true, type: 'number', min: 1, message: '请填写月综合到手下限', trigger: 'blur' }],
  salaryMax: [
    { required: true, type: 'number', message: '请填写月综合到手上限', trigger: 'blur' },
    {
      validator: (_r, v: number | undefined, cb) => {
        if (v == null) return cb()
        if (form.salaryMin != null && v < form.salaryMin) return cb(new Error('上限不能低于下限'))
        if (v >= 100000) return cb(new Error('上限需低于 100000'))
        cb()
      },
      trigger: 'blur',
    },
  ],
  payFrequency: pick('请选择发薪方式'),
  salaryStructure: [{ required: true, type: 'array', min: 1, message: '请选择薪资构成（至少 1 项）', trigger: 'change' }],
  shiftType: pick('请选择班次'),
  standType: pick('请选择站坐类型'),
  physicalLevel: pick('请选择体力强度'),
  overtimeReq: pick('请选择加班要求'),
  dormType: pick('请选择住宿条件'),
  mealType: pick('请选择餐饮条件'),
  latestArrival: pick('请选择最晚到岗要求'),
  newbieFriendly: yesNo('请选择是否新手友好'),
  trainingProvided: yesNo('请选择是否提供培训'),
  ageMin: [{ required: true, type: 'number', min: AGE_MIN, max: AGE_MAX, message: `年龄须在 ${AGE_MIN}–${AGE_MAX} 岁之间`, trigger: 'change' }],
  ageMax: [
    { required: true, type: 'number', min: AGE_MIN, max: AGE_MAX, message: `年龄须在 ${AGE_MIN}–${AGE_MAX} 岁之间`, trigger: 'change' },
    {
      validator: (_r, _v, cb) => (form.ageMin <= form.ageMax ? cb() : cb(new Error('最小年龄不能大于最大年龄'))),
      trigger: 'change',
    },
  ],
  duties: [
    { required: true, message: '请填写岗位职责', trigger: 'blur' },
    { max: 2000, message: '岗位职责 2000 字以内', trigger: 'blur' },
  ],
  interviewAddress: [{ required: true, message: '请填写面试地址', trigger: 'blur' }],
  quotaTotal: [{ required: true, type: 'number', min: minQuota.value, max: 9999, message: `名额为 ${minQuota.value}–9999`, trigger: 'change' }],
  requiredDocuments: [{ type: 'array', max: 10, message: '所需证件最多 10 项', trigger: 'change' }],
}))

function toRequest(): JobRequest {
  return {
    projectId: form.projectId,
    title: form.title.trim(),
    jobTags: [...form.jobTags],
    factoryJob: form.factoryJob,
    salaryMin: form.salaryMin ?? 0,
    salaryMax: form.salaryMax ?? 0,
    payFrequency: form.payFrequency as PayFrequency,
    salaryStructure: [...form.salaryStructure],
    shiftType: form.shiftType as ShiftType,
    standType: form.standType as StandType,
    physicalLevel: form.physicalLevel as PhysicalLevel,
    overtimeReq: form.overtimeReq as OvertimeReq,
    dormType: form.dormType as DormType,
    dormRoomSize: dormOn.value ? form.dormRoomSize : undefined,
    dormAircon: dormOn.value ? form.dormAircon : undefined,
    dormPrivateBath: dormOn.value ? form.dormPrivateBath : undefined,
    mealType: form.mealType as MealType,
    minWorkYears: form.minWorkYears,
    ageMin: form.ageMin,
    ageMax: form.ageMax,
    latestArrival: form.latestArrival as LatestArrival,
    newbieFriendly: form.newbieFriendly as boolean,
    trainingProvided: form.trainingProvided as boolean,
    duties: form.duties.trim(),
    benefits: form.benefits.trim() || undefined,
    requiredDocuments: form.requiredDocuments.map((d) => d.trim()).filter(Boolean),
    notes: form.notes.trim() || undefined,
    interviewAddress: form.interviewAddress.trim(),
    interviewTimeDesc: form.interviewTimeDesc.trim() || undefined,
    quotaTotal: form.quotaTotal,
  }
}

/** 项目甲方没有有效合同（TEN_4004）时，原因后面接的下一步（两条保存路径同一句） */
const CONTRACT_HINT = '请先在「项目与甲方 → 合作合同」上传合同并等待平台审核通过。'
const contractHint = (e: unknown) => (isApiError(e, 'TEN_4004') ? CONTRACT_HINT : undefined)

/** 保存被后端业务拒绝的原因：写在底部操作条上，保存置灰，改了表单再放开 */
const saveWhy = ref('')
watch(form, () => (saveWhy.value = ''), { deep: true })

/** 最近一次保存失败的错误：字段校验（JOB_FIELD_INVALID）的文案原样显示，不加前缀 */
let lastError: unknown = null
async function request() {
  lastError = null
  try {
    if (isEdit.value && job.value) await tenantApi.updateJob(job.value.jobId, toRequest())
    else await tenantApi.createJob(toRequest())
  } catch (e) {
    lastError = e
    throw e
  }
}
const fieldInvalid = (e: unknown) => isApiError(e, 'JOB_FIELD_INVALID')
function done() {
  ElMessage.success(isEdit.value ? '已保存，岗位已重新提交平台审核' : '岗位已提交，等待平台审核')
  router.push('/pm/jobs')
}

async function submit() {
  if (saving.value) return
  const ok = await formRef.value?.validate().catch(() => false)
  if (!ok) {
    ElMessage.warning('还有必填项没填或填得不对，请检查标红的字段')
    return
  }
  if (project.value && !project.value.contractEffective) {
    ElMessage.warning('该项目的甲方没有审核通过且在有效期内的合作合同，无法发布岗位')
    return
  }
  if (reauditWarn.value) {
    // 确认框里提交（规范 Page States「后台确认框一律在框内提交」）：确认按钮转圈，被拒时原因留在框里和操作条上
    const s = boxSubmit(
      '保存后将重新提交平台审核，审核期间暂停匹配。确定保存？',
      '保存',
      request,
      (why) => (saveWhy.value = fieldInvalid(lastError) ? errorMessage(lastError) : why),
      contractHint,
    )
    try {
      await ElMessageBox.confirm(s.message, '重新提交审核', {
        type: 'warning',
        confirmButtonText: '保存并提交审核',
        cancelButtonText: '取消',
        beforeClose: s.beforeClose,
      })
    } catch {
      return
    }
    done()
    return
  }
  saving.value = true
  try {
    await request()
    done()
  } catch (e) {
    saving.value = false
    if (fieldInvalid(e)) saveWhy.value = errorMessage(e)
    else if (isBlocked(e)) saveWhy.value = `暂时不能保存：${errorMessage(e)}${contractHint(e) ? `。${CONTRACT_HINT}` : ''}`
    if (isApiError(e, 'TEN_4004')) {
      ElMessageBox.alert(`${errorMessage(e)}。${CONTRACT_HINT}`, '无法发布', {
        confirmButtonText: '知道了',
      })
    } else {
      ElMessage.error(errorMessage(e))
    }
  } finally {
    saving.value = false
  }
}

/** 预览卡上的标签：只摆岗位事实（字典中文名），不拼「包吃住」之类的说法 */
const preview = computed(() => {
  const chips: string[] = []
  if (form.payFrequency) chips.push(label('PayFrequency', form.payFrequency))
  if (form.shiftType) chips.push(label('ShiftType', form.shiftType))
  if (form.dormType) chips.push(label('DormType', form.dormType))
  if (dormOn.value && form.dormRoomSize) chips.push(`${form.dormRoomSize} 人间${form.dormAircon ? '·空调' : ''}`)
  if (form.mealType) chips.push(label('MealType', form.mealType))
  chips.push(`剩 ${Math.max(0, form.quotaTotal - (job.value?.quotaOccupied ?? 0))} 名额`)
  return chips
})
</script>

<template>
  <div class="page">
    <div class="page-hd">
      <div>
        <h2>{{ isEdit ? '编辑岗位' : '创建岗位' }}</h2>
        <p>岗位信息将作为 AI 问薪匹配的输入，并直接展示于求职者端岗位详情页。带 * 的都要填，缺一项不能提交审核</p>
      </div>
    </div>

    <div v-loading="loading" class="body">
    <div v-if="loadError" class="card">
      <div class="state-box">
        <IconCircleExclamationPoint :size="48" />
        <h4>{{ loadError }}</h4>
        <p>请检查网络后重新加载</p>
        <el-button @click="init">重新加载</el-button>
      </div>
    </div>

    <template v-else>
      <div v-if="reauditWarn" class="notice-bar notice-bar--warn tip">
        <IconInfo :size="16" class="notice-bar-i" />
        <span><b>该岗位当前为「{{ label('JobStatus', job?.status) }}」：</b>保存后将重新提交平台审核，审核期间暂停匹配。仅调整名额请回到列表使用「名额」按钮（无需审核）。</span>
      </div>
      <div v-if="job?.auditRemark && (job.status === 'REJECTED' || job.status === 'FORCE_OFFLINE')" class="notice-bar notice-bar--danger tip">
        <IconTriangleExclamationPoint :size="16" class="notice-bar-i" />
        <span><b>{{ job.status === 'REJECTED' ? '平台驳回原因' : '强制下架原因' }}：</b>{{ job.auditRemark }}</span>
      </div>
      <div v-if="missingOnLoad.length" class="notice-bar notice-bar--warn tip">
        <IconTriangleExclamationPoint :size="16" class="notice-bar-i" />
        <span>
          <b>标签待补全：</b>
          <template v-if="stillMissing.length">这个岗位还缺 {{ stillMissing.map((m) => m.name).join('、') }}，下面已标红，补齐后才能保存。</template>
          <template v-else>缺的项都补上了，保存后生效。</template>
          其余标签是系统按原来的岗位信息补的默认值，请顺便核对是否和岗位实际一致。
        </span>
      </div>
      <div v-if="ageAdjusted" class="notice-bar notice-bar--warn tip">
        <IconInfo :size="16" class="notice-bar-i" />
        <span><b>年龄要求已调整：</b>年龄要求现在只能填 {{ AGE_MIN }}–{{ AGE_MAX }} 岁，原来填的 {{ job?.ageMin }}–{{ job?.ageMax }} 岁超出了范围，已按范围改好，请核对。</span>
      </div>
      <div v-if="!isEdit && !loading && !projects.length" class="notice-bar notice-bar--warn tip">
        <IconInfo :size="16" class="notice-bar-i" />
        <span><b>暂无进行中的项目：</b>岗位要发布在进行中、且甲方有有效合作合同的项目下，请先在「项目与甲方」建好项目并上传合同。</span>
      </div>

      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" class="job-form" scroll-to-error>
        <div class="layout">
          <div class="cards">
            <section class="card">
              <div class="card__hd"><h3>基本信息</h3></div>
              <div class="card__bd fields">
                <el-form-item label="岗位名称" prop="title"><el-input v-model="form.title" maxlength="64" placeholder="如：SMT 贴片操作工" /></el-form-item>
                <el-form-item label="所属项目" prop="projectId">
                  <el-select v-model="form.projectId" filterable placeholder="选择项目" style="width: 100%" :disabled="isEdit" no-data-text="暂无进行中的项目">
                    <el-option v-for="p in projects" :key="p.projectId" :label="p.name" :value="p.projectId" :disabled="!p.contractEffective">
                      <span>{{ p.name }}</span>
                      <span class="opt-r">{{ p.contractEffective ? p.clientName : '无有效合同' }}</span>
                    </el-option>
                  </el-select>
                  <div v-if="isEdit" class="field-hint">岗位创建后不能更换所属项目</div>
                </el-form-item>
                <el-form-item label="工种" prop="jobTags" class="full">
                  <el-select v-model="form.jobTags" multiple :multiple-limit="MAX_JOB_TAGS" placeholder="选择工种（可多选）" style="width: 100%">
                    <el-option v-for="o in options('JobType')" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                  <div class="field-hint">选 1–{{ MAX_JOB_TAGS }} 个，第一个是主工种。求职者选了「绝对不做」其中任何一个，这个岗位就不会推荐给他，所以只选岗位真正要干的活。</div>
                </el-form-item>
                <el-form-item label="岗位性质">
                  <el-switch v-model="form.factoryJob" active-text="工厂岗位" inactive-text="非工厂岗位" />
                </el-form-item>
                <el-form-item label="岗位职责" prop="duties" class="full">
                  <el-input v-model="form.duties" type="textarea" :rows="4" maxlength="2000" show-word-limit placeholder="逐条描述岗位工作内容…" />
                </el-form-item>
              </div>
            </section>

            <section class="card">
              <div class="card__hd"><h3>薪资</h3></div>
              <div class="card__bd fields">
                <div class="notice-bar sec-tip">
                  <IconInfo :size="16" class="notice-bar-i" />
                  <span><b>填月综合到手（不是底薪）：</b>正常出勤一个月，底薪、计件、加班费等加在一起，扣完社保和个税实际拿到手的钱。只填底薪会让匹配不准，到岗后和实际不符按诚信分处理。</span>
                </div>
                <el-form-item label="月综合到手下限（元）" prop="salaryMin">
                  <el-input-number v-model="form.salaryMin" :min="1" :max="99999" :step="100" :controls="false" placeholder="最低，如 5800" class="num-left" style="width: 100%" @change="form.salaryMax != null && formRef?.validateField('salaryMax').catch(() => undefined)" />
                </el-form-item>
                <el-form-item label="月综合到手上限（元）" prop="salaryMax">
                  <el-input-number v-model="form.salaryMax" :min="1" :max="99999" :step="100" :controls="false" placeholder="最高，如 6800" class="num-left" style="width: 100%" />
                </el-form-item>
                <el-form-item label="发薪方式" prop="payFrequency">
                  <el-select v-model="form.payFrequency" placeholder="选择发薪方式" style="width: 100%">
                    <el-option v-for="o in options('PayFrequency')" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
                <el-form-item label="薪资构成" prop="salaryStructure" class="full">
                  <el-checkbox-group v-model="form.salaryStructure" class="checks-wrap">
                    <el-checkbox v-for="o in options('SalaryPart')" :key="o.value" :value="o.value">{{ o.label }}</el-checkbox>
                  </el-checkbox-group>
                  <div class="field-hint">可多选。只说明工资由哪几部分组成，不写金额，不代表承诺。</div>
                </el-form-item>
                <el-form-item label="福利待遇" class="full">
                  <el-input v-model="form.benefits" type="textarea" :rows="2" maxlength="500" show-word-limit placeholder="如：五险、免费班车、发工作服" />
                  <div class="field-hint">只描述事实，不要写补贴金额、夫妻房保证之类的承诺。</div>
                </el-form-item>
              </div>
            </section>

            <section class="card">
              <div class="card__hd"><h3>工作条件</h3></div>
              <div class="card__bd fields">
                <el-form-item label="班次" prop="shiftType">
                  <el-select v-model="form.shiftType" placeholder="选择班次" style="width: 100%">
                    <el-option v-for="o in options('ShiftType')" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
                <el-form-item label="站坐类型" prop="standType">
                  <el-select v-model="form.standType" placeholder="选择站坐类型" style="width: 100%">
                    <el-option v-for="o in options('StandType')" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
                <el-form-item label="体力强度" prop="physicalLevel">
                  <el-select v-model="form.physicalLevel" placeholder="选择体力强度" style="width: 100%">
                    <el-option v-for="o in options('PhysicalLevel')" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
                <el-form-item label="加班要求" prop="overtimeReq">
                  <el-select v-model="form.overtimeReq" placeholder="选择加班要求" style="width: 100%">
                    <el-option v-for="o in options('OvertimeReq')" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
                <p class="field-hint full">这四项要和岗位实际一致：求职者选了「不接受」夜班、站班或体力活的，对应岗位不会推荐给他。</p>
              </div>
            </section>

            <section class="card">
              <div class="card__hd"><h3>食宿</h3></div>
              <div class="card__bd fields">
                <div class="notice-bar sec-tip">
                  <IconInfo :size="16" class="notice-bar-i" />
                  <span>住宿、餐饮只描述事实，不要写补贴金额、夫妻房保证之类的承诺。还不确定的选「待确认」。</span>
                </div>
                <el-form-item label="住宿条件" prop="dormType">
                  <el-select v-model="form.dormType" placeholder="选择住宿条件" style="width: 100%">
                    <el-option v-for="o in options('DormType')" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
                <el-form-item label="餐饮条件" prop="mealType">
                  <el-select v-model="form.mealType" placeholder="选择餐饮条件" style="width: 100%">
                    <el-option v-for="o in options('MealType')" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                </el-form-item>
                <template v-if="dormOn">
                  <el-form-item label="宿舍人数（人/间）">
                    <el-input-number v-model="form.dormRoomSize" :min="1" :max="20" placeholder="如 4" />
                  </el-form-item>
                  <el-form-item label="宿舍设施">
                    <div class="checks">
                      <el-checkbox v-model="form.dormAircon">空调</el-checkbox>
                      <el-checkbox v-model="form.dormPrivateBath">独立卫浴</el-checkbox>
                    </div>
                  </el-form-item>
                </template>
              </div>
            </section>

            <section class="card">
              <div class="card__hd"><h3>到岗与要求</h3></div>
              <div class="card__bd fields">
                <el-form-item label="最晚到岗要求" prop="latestArrival" class="full">
                  <el-select v-model="form.latestArrival" placeholder="选择最晚到岗要求" style="width: 100%">
                    <el-option v-for="o in options('LatestArrival')" :key="o.value" :label="o.label" :value="o.value" />
                  </el-select>
                  <div class="field-hint">求职者能到岗的时间比这里晚，这个岗位就不会推荐给他。</div>
                </el-form-item>
                <el-form-item label="是否新手友好" prop="newbieFriendly">
                  <el-radio-group v-model="form.newbieFriendly">
                    <el-radio :value="true">新手可以做</el-radio>
                    <el-radio :value="false">需要有经验</el-radio>
                  </el-radio-group>
                </el-form-item>
                <el-form-item label="是否提供培训" prop="trainingProvided">
                  <el-radio-group v-model="form.trainingProvided">
                    <el-radio :value="true">提供培训</el-radio>
                    <el-radio :value="false">不提供培训</el-radio>
                  </el-radio-group>
                </el-form-item>
                <el-form-item label="最小年龄" prop="ageMin">
                  <el-input-number v-model="form.ageMin" :min="AGE_MIN" :max="AGE_MAX" style="width: 100%" @change="formRef?.validateField('ageMax').catch(() => undefined)" />
                </el-form-item>
                <el-form-item label="最大年龄" prop="ageMax">
                  <el-input-number v-model="form.ageMax" :min="AGE_MIN" :max="AGE_MAX" style="width: 100%" />
                  <div class="field-hint">年龄要求 {{ AGE_MIN }}–{{ AGE_MAX }} 岁。年龄不在范围内的求职者不会被推荐。</div>
                </el-form-item>
                <el-form-item label="工作经验">
                  <el-select v-model="form.minWorkYears" style="width: 100%">
                    <el-option :value="0" label="不限" />
                    <el-option :value="1" label="1 年以上" />
                    <el-option :value="2" label="2 年以上" />
                    <el-option :value="3" label="3 年以上" />
                  </el-select>
                </el-form-item>
                <el-form-item label="所需证件" prop="requiredDocuments" class="full">
                  <el-select v-model="form.requiredDocuments" multiple filterable allow-create default-first-option :reserve-keyword="false" placeholder="选择或输入后回车添加" style="width: 100%">
                    <el-option v-for="d in DOC_SUGGEST" :key="d" :label="d" :value="d" />
                  </el-select>
                </el-form-item>
                <el-form-item label="注意事项" class="full">
                  <el-input v-model="form.notes" type="textarea" :rows="2" maxlength="500" show-word-limit placeholder="纹身要求、体检项目、试岗期等…" />
                </el-form-item>
              </div>
            </section>

            <section class="card">
              <div class="card__hd"><h3>面试</h3></div>
              <div class="card__bd fields">
                <el-form-item label="面试地址" prop="interviewAddress">
                  <el-input v-model="form.interviewAddress" maxlength="200" placeholder="如：立讯精密二期 · 招聘大厅" />
                </el-form-item>
                <el-form-item label="面试时间">
                  <el-input v-model="form.interviewTimeDesc" maxlength="100" placeholder="如：每日 09:00 / 14:00（工作日）" />
                </el-form-item>
              </div>
            </section>

            <section class="card">
              <div class="card__hd"><h3>名额</h3></div>
              <div class="card__bd fields">
                <el-form-item label="招聘总名额" prop="quotaTotal">
                  <el-input-number v-model="form.quotaTotal" :min="minQuota" :max="9999" step-strictly />
                  <div v-if="job" class="field-hint">已被报名占用 {{ job.quotaOccupied }} 个，总名额不能低于该数。</div>
                </el-form-item>
              </div>
            </section>
          </div>

          <div class="col-r">
            <section class="card">
              <div class="card__hd"><h3>甲方合同关联</h3><span class="status-tag status-tag--info">平台强审</span></div>
              <div class="card__bd">
                <p class="para">岗位必须发布在<b>有审核通过且在有效期内合作合同</b>的甲方项目下，平台将核对岗位与甲方的相关性。</p>
                <template v-if="project">
                  <dl class="kv"><dt>项目</dt><dd>{{ project.name }}</dd></dl>
                  <dl class="kv"><dt>甲方企业</dt><dd>{{ project.clientName }}</dd></dl>
                  <dl class="kv"><dt>工作区域</dt><dd>{{ [project.province, project.city, project.district].filter(Boolean).join(' ') || '—' }}</dd></dl>
                  <dl class="kv">
                    <dt>合同状态</dt>
                    <dd><span v-if="project.contractEffective" class="status-tag status-tag--success">合同有效</span><span v-else class="status-tag status-tag--danger">无有效合同</span></dd>
                  </dl>
                  <div v-if="!project.province || !project.district" class="notice-bar notice-bar--warn side-tip">
                    <IconInfo :size="16" class="notice-bar-i" />
                    <span>这个项目的工作区域还没填全（缺{{ [!project.province ? '省份' : '', !project.district ? '区县' : ''].filter(Boolean).join('、') }}），通勤匹配会不准。请到「项目与甲方」编辑项目补上。</span>
                  </div>
                  <div v-if="!project.contractEffective" class="notice-bar notice-bar--danger side-tip">
                    <IconTriangleExclamationPoint :size="16" class="notice-bar-i" />
                    <span>该甲方暂无有效合同，无法发布岗位。请先到「项目与甲方 → 合作合同」上传。</span>
                  </div>
                </template>
                <p v-else class="field-hint">请先选择所属项目。下拉中置灰的项目为甲方无有效合同。</p>
                <el-button v-if="meStore.can('CLIENT_CONTRACT_MANAGE')" link type="primary" class="side-link" @click="router.push({ path: '/settings/projects', query: { tab: 'contracts' } })">管理项目与合同 →</el-button>
              </div>
            </section>

            <section class="card">
              <div class="card__hd"><h3>求职者端预览</h3><DictTag v-if="job" type="JobStatus" :value="job.status" /></div>
              <div class="card__bd">
                <div class="pv">
                  <div class="pv-main">
                    <b class="pv-title">{{ form.title || '岗位名称' }}</b>
                    <div class="pv-sub">{{ project?.name ?? '所属项目' }} · {{ meStore.me?.company.shortName || meStore.me?.company.name }}</div>
                    <div v-if="form.salaryMin || form.salaryMax" class="pv-salary">{{ salaryRange(form.salaryMin, form.salaryMax) }}<small>元/月（综合到手）</small></div>
                    <div v-else class="pv-salary pv-salary--empty">薪资待填写</div>
                    <div class="pv-tags"><span v-for="c in preview" :key="c" class="status-tag">{{ c }}</span></div>
                  </div>
                  <div class="pv-ft"><span class="pv-sub">{{ form.interviewAddress || '面试地址' }}</span><span class="status-tag status-tag--info">报名面试</span></div>
                </div>
                <p class="field-hint">该卡片仅在求职者完成 AI 问薪匹配、且匹配度达到平台展示线时出现，平台不提供岗位列表浏览。</p>
              </div>
            </section>
          </div>
        </div>
      </el-form>
    </template>
    </div>

    <!-- 底部固定操作条（规范第 6 类）：取消 / 保存，保存用主色；被拒原因写在按钮左边 -->
    <div class="save-bar">
      <p v-if="saveWhy" class="blocked-why save-bar-why" role="alert">{{ saveWhy }}</p>
      <span class="spacer" />
      <el-button @click="router.push('/pm/jobs')">取消</el-button>
      <el-button type="primary" :loading="saving" :disabled="!!loadError || !meStore.can('JOB_MANAGE') || !!saveWhy" @click="submit">
        {{ isEdit ? '保存并提交审核' : '提交审核并发布' }}
      </el-button>
    </div>
  </div>
</template>

<style scoped>
.page { min-height: calc(100vh - var(--layout-top-height) - var(--space-page) * 2); display: flex; flex-direction: column; }
.tip { margin-bottom: var(--space-gap); }
.body { margin-bottom: var(--space-gap); }
/* 加载遮罩：只盖页面头以下；表单很长时转圈不落到首屏以下 */
.body :deep(.el-loading-spinner) { top: min(50%, 40vh); }
.layout { display: grid; grid-template-columns: minmax(0, 3fr) minmax(0, 2fr); gap: var(--space-gap); align-items: start; }
.cards, .col-r { display: grid; gap: var(--space-gap); align-content: start; }
.col-r { position: sticky; top: calc(var(--layout-top-height) + var(--space-page)); }
/* 每区两列字段；长文本占满一行 */
.fields { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0 var(--space-4); }
.fields .full { grid-column: 1 / -1; }
.field-hint { margin: var(--space-1) 0 0; font-size: var(--font-size-min); line-height: 1.5; color: var(--text-3); }
/* 分组里的整行说明：占满两列，和下面的字段隔开 */
.sec-tip { grid-column: 1 / -1; margin-bottom: var(--space-3); }
p.field-hint.full { margin: 0 0 var(--space-3); }
.opt-r { float: right; font-size: var(--font-size-min); color: var(--text-3); }
.checks { display: flex; gap: var(--space-6); }
.checks-wrap { display: flex; flex-wrap: wrap; gap: 0 var(--space-6); }
.para { margin: 0 0 var(--space-3); font-size: var(--font-size-aux); line-height: 1.8; color: var(--text-2); }
.para b { color: var(--text-1); font-weight: var(--font-weight-semibold); }
.side-tip { margin-top: var(--space-3); }
.side-link { margin-top: var(--space-2); }
.pv { border: 1px solid var(--border); border-radius: var(--radius-card); overflow: hidden; margin-bottom: var(--space-3); }
.pv-main { padding: var(--space-3); }
.pv-title { font-size: var(--font-size-section); font-weight: var(--font-weight-semibold); color: var(--text-1); }
.pv-sub { display: block; margin-top: var(--space-1); font-size: var(--font-size-min); color: var(--text-3); }
.pv-salary { margin-top: var(--space-2); font-size: var(--font-size-title); font-weight: var(--font-weight-semibold); color: var(--salary); }
.pv-salary small { margin-left: var(--space-1); font-size: var(--font-size-min); font-weight: var(--font-weight-regular); color: var(--text-3); }
.pv-salary--empty { font-size: var(--font-size-body); font-weight: var(--font-weight-regular); color: var(--text-3); }
/* 数字输入框与其它输入框一致：内容和占位提示都靠左 */
.num-left :deep(.el-input__inner) { text-align: left; }
.pv-tags { display: flex; flex-wrap: wrap; gap: var(--space-1); margin-top: var(--space-2); }
.pv-ft { display: flex; justify-content: space-between; align-items: center; gap: var(--space-2); padding: var(--space-2) var(--space-3); background: var(--bg-fill); border-top: 1px solid var(--divider); }
.pv-ft .pv-sub { margin-top: 0; }
.save-bar {
  position: sticky; bottom: 0; z-index: 10; display: flex; align-items: center; gap: var(--space-3);
  margin: auto calc(var(--space-page) * -1) calc(var(--space-page) * -1); padding: var(--space-3) var(--space-page);
  background: var(--bg-card); border-top: 1px solid var(--border);
}
.save-bar .el-button + .el-button { margin-left: 0; }
.save-bar-why { min-width: 0; }
</style>
