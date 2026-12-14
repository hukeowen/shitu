<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox, type ElTable } from 'element-plus'
import { errorMessage, tenantApi, type DailyPayRecord, type DailyPayRoster, type DailyPayRow, type DutyWeek } from '@shitu/api-client'
import { IconCircleExclamationPoint, IconClipboardList, IconInfo, IconWallet } from '@shitu/ui-icons'
import { boxSubmit } from '@/composables/boxSubmit'
import { exportList, type CsvColumn } from '@/utils/exportCsv'
import { fmtDateTime, fmtYuan } from '@/utils/format'
import { addDays, parseLocal, shNow, ymd } from '@/utils/time'

/**
 * 在岗确认与日结（D-67 / D-68 的电脑端入口）：
 * - 每周在岗确认：上周、本周各项目几人在职、谁标了请假旷工，一键确认；
 * - 日结发放：选日期，表格里勾人、填金额，一次登记；当天旷工 / 请假 / 已登记的人勾不上；
 * - 日结台账：按工钱日期查一段时间的全部登记（含已撤销），看合计、导出。
 */
type Tab = 'week' | 'pay' | 'records'
const TABS: { key: Tab; label: string }[] = [
  { key: 'week', label: '每周在岗确认' },
  { key: 'pay', label: '日结发放' },
  { key: 'records', label: '日结台账' },
]
const tab = ref<Tab>('week')
const today = () => ymd(shNow())
const md = (v: string) => {
  const d = parseLocal(v)
  return d ? `${d.getMonth() + 1} 月 ${d.getDate()} 日` : v
}

// ================================================================== 每周在岗确认
const weeks = ref<DutyWeek[]>([])
const weeksLoading = ref(false)
const weeksError = ref('')
async function loadWeeks() {
  weeksLoading.value = true
  weeksError.value = ''
  try {
    // 本周在前
    weeks.value = [...(await tenantApi.dutyWeeks())].reverse()
  } catch (e) {
    weeksError.value = errorMessage(e, '在岗情况加载失败')
  } finally {
    weeksLoading.value = false
  }
}
const WEEKDAY = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
const dayText = (d: { date: string; type: string }) => `${WEEKDAY[parseLocal(d.date)?.getDay() ?? 0]}${d.type === 'ABSENT' ? '旷工' : '请假'}`
const weekWord = (w: DutyWeek) => (w.current ? '本周' : '上周')

async function confirmWeek(w: DutyWeek) {
  const n = w.exceptions.length
  const s = boxSubmit(
    `${md(w.weekStart)} 到 ${md(w.weekEnd)}，一共 ${w.headcount} 人。${n ? `其中 ${n} 人标了请假 / 旷工（共 ${w.absenceDays} 天），其余的人这一周都算在岗。` : '没有人标请假 / 旷工，所有人这一周都算在岗。'}在岗天数关系到预支和计费，有人没来还没标的，请先到「人员管理」标记再确认。`,
    '确认在岗',
    () => tenantApi.confirmDutyWeek(w.weekStart),
  )
  try {
    await ElMessageBox.confirm(s.message, `确认${weekWord(w)}全部在岗`, { type: 'warning', confirmButtonText: '确认全部在岗', cancelButtonText: '取消', beforeClose: s.beforeClose })
  } catch {
    return
  }
  ElMessage.success(`已确认${weekWord(w)}在岗`)
  loadWeeks()
}

// ================================================================== 日结发放
const payDate = ref(today())
const roster = ref<DailyPayRoster | null>(null)
const payLoading = ref(false)
const payError = ref('')
const onlyDaily = ref(true)
const table = ref<InstanceType<typeof ElTable> | null>(null)
const picked = ref<DailyPayRow[]>([])
const amounts = reactive<Record<string, number | undefined>>({})
const unified = ref<number | undefined>()
const remark = ref('')
const saving = ref(false)
const skipped = ref<{ name: string; reason: string }[]>([])

const minDate = computed(() => roster.value?.minDate ?? ymd(addDays(shNow(), -7)))
const maxAmount = computed(() => roster.value?.maxAmount ?? 2000)
const outOfRange = (d: Date) => ymd(d) > today() || ymd(d) < minDate.value

async function loadRoster() {
  payLoading.value = true
  payError.value = ''
  try {
    const r = await tenantApi.dailyPayRoster(payDate.value)
    roster.value = r
    if (!r.rows.some((x) => x.dailyJob)) onlyDaily.value = false
    picked.value = []
  } catch (e) {
    payError.value = errorMessage(e, '名单加载失败')
    roster.value = null
  } finally {
    payLoading.value = false
  }
}
const allRows = computed(() => roster.value?.rows ?? [])
const dailyCount = computed(() => allRows.value.filter((r) => r.dailyJob).length)
const payRows = computed(() => (onlyDaily.value ? allRows.value.filter((r) => r.dailyJob) : allRows.value))
const payable = (r: DailyPayRow) => !r.blockReason && !r.payId
const paidRows = computed(() => allRows.value.filter((r) => r.payId))
const paidTotal = computed(() => paidRows.value.reduce((s, r) => s + Number(r.paidAmount ?? 0), 0))
const STATE: Record<DailyPayRow['state'], { text: string; cls: string }> = {
  ON_DUTY: { text: '在岗', cls: 'status-tag--success' },
  LEAVE: { text: '请假', cls: 'status-tag--warning' },
  ABSENT: { text: '旷工', cls: 'status-tag--danger' },
}
function onSelect(rows: DailyPayRow[]) {
  picked.value = rows
  rows.forEach((r) => {
    if (amounts[r.employmentId] == null && unified.value) amounts[r.employmentId] = unified.value
  })
}
function applyUnified() {
  if (!unified.value) return void ElMessage.warning('先填每人发多少')
  if (!picked.value.length) return void ElMessage.info('勾选的人会自动填上这个金额')
  picked.value.forEach((r) => (amounts[r.employmentId] = unified.value))
  ElMessage.success(`已给 ${picked.value.length} 人填上 ${unified.value} 元`)
}
const valid = (v: number | undefined) => v != null && v > 0 && v <= maxAmount.value
const missing = computed(() => picked.value.filter((r) => !valid(amounts[r.employmentId])))
const total = computed(() => picked.value.reduce((s, r) => s + (valid(amounts[r.employmentId]) ? Number(amounts[r.employmentId]) : 0), 0))

async function submitPay() {
  if (saving.value || !picked.value.length) return
  if (missing.value.length) return void ElMessage.warning(`${missing.value[0].name} 等 ${missing.value.length} 人还没填对金额（大于 0、不超过 ${maxAmount.value} 元）`)
  const list = [...picked.value]
  const risky = list.filter((r) => r.warnings.length)
  const s = boxSubmit(
    `${md(payDate.value)} 的工钱，${list.length} 人，合计 ${fmtYuan(total.value)}。${risky.length ? `请留意：${risky.slice(0, 5).map((r) => `${r.name}（${r.warnings.join('，')}）`).join('、')}${risky.length > 5 ? ` 等 ${risky.length} 人` : ''}。` : ''}登记后本人会马上收到通知，并能在手机上查到这笔钱。平台不代发，请确认钱已经发到本人手里。登记错了 24 小时内可以撤销。`,
    '登记',
    async () => {
      const r = await tenantApi.dailyPayBatch(payDate.value, list.map((x) => ({ employmentId: x.employmentId, amount: Number(amounts[x.employmentId]) })), remark.value.trim() || undefined)
      const names = new Map(list.map((x) => [x.employmentId, x.employeeNo ? `${x.name}（${x.employeeNo}）` : x.name]))
      skipped.value = r.skipped.map((x) => ({ name: names.get(x.employmentId) ?? x.employmentId, reason: x.reason }))
      ElMessage[r.skipped.length ? 'warning' : 'success'](r.skipped.length ? `已登记 ${r.paid} 人，有 ${r.skipped.length} 人没登记上` : `已登记 ${r.paid} 人`)
    },
  )
  saving.value = true
  try {
    await ElMessageBox.confirm(s.message, `给 ${list.length} 人登记日结工钱`, { type: 'warning', confirmButtonText: '确认已发放', cancelButtonText: '取消', beforeClose: s.beforeClose })
  } catch {
    saving.value = false
    return
  }
  saving.value = false
  list.forEach((x) => delete amounts[x.employmentId])
  remark.value = ''
  loadRoster()
}

async function voidPay(payId: string, who: string, amount: number | null | undefined, after: () => void) {
  const s = boxSubmit(`${who} · ${fmtYuan(amount)}。撤销后本人会收到通知，这天可以重新登记。`, '撤销', (reason) => {
    if (!reason) return Promise.reject(new Error('请写明撤销原因'))
    return tenantApi.voidDailyPay(payId, reason)
  })
  try {
    await ElMessageBox.prompt(s.message, '撤销这笔登记', {
      confirmButtonText: '确认撤销',
      cancelButtonText: '取消',
      confirmButtonClass: 'el-button--danger is-plain btn-reject',
      inputPlaceholder: '撤销原因（必填），如：金额填错',
      inputValidator: (v) => (v && v.trim() ? true : '请写明撤销原因'),
      type: 'warning',
      beforeClose: s.beforeClose,
    })
  } catch {
    return
  }
  ElMessage.success('已撤销')
  after()
}

// ================================================================== 日结台账
const monthStart = () => today().slice(0, 8) + '01'
const range = ref<[string, string]>([monthStart(), today()])
const records = ref<DailyPayRecord[]>([])
const recLoading = ref(false)
const recError = ref('')
const pg = reactive({ page: 1, pageSize: 20 })
const pageRecords = computed(() => records.value.slice((pg.page - 1) * pg.pageSize, pg.page * pg.pageSize))
async function loadRecords() {
  if (!range.value) return
  recLoading.value = true
  recError.value = ''
  try {
    records.value = await tenantApi.dailyPayRecords(range.value[0], range.value[1])
    pg.page = 1
  } catch (e) {
    recError.value = errorMessage(e, '台账加载失败')
    records.value = []
  } finally {
    recLoading.value = false
  }
}
const recPaid = computed(() => records.value.filter((r) => r.status === 'PAID'))
const recTotal = computed(() => recPaid.value.reduce((s, r) => s + Number(r.amount), 0))
const recPeople = computed(() => new Set(recPaid.value.map((r) => r.employmentId)).size)
const recVoided = computed(() => records.value.length - recPaid.value.length)
const REC_COLUMNS: CsvColumn<DailyPayRecord>[] = [
  { header: '工钱日期', value: (r) => r.workDate, kind: 'date' },
  { header: '员工', value: (r) => r.name },
  { header: '工号', value: (r) => r.employeeNo, kind: 'text' },
  { header: '项目', value: (r) => r.projectName },
  { header: '岗位', value: (r) => r.jobTitle },
  { header: '金额', value: (r) => r.amount },
  { header: '状态', value: (r) => (r.status === 'PAID' ? '已登记' : '已撤销') },
  { header: '备注', value: (r) => r.remark },
  { header: '登记人', value: (r) => r.createdByName },
  { header: '登记时间', value: (r) => r.createdAt, kind: 'datetime' },
  { header: '撤销人', value: (r) => r.voidedByName },
  { header: '撤销时间', value: (r) => r.voidedAt, kind: 'datetime' },
  { header: '撤销原因', value: (r) => r.voidReason },
]
function doExport() {
  exportList({ name: `日结台账-${range.value[0]}至${range.value[1]}`, columns: REC_COLUMNS, rows: records.value })
}

const loaded = new Set<Tab>()
function enter(t: Tab) {
  if (loaded.has(t)) return
  loaded.add(t)
  if (t === 'week') loadWeeks()
  else if (t === 'pay') loadRoster()
  else loadRecords()
}
watch(tab, enter)
onMounted(() => enter(tab.value))
function refresh() {
  if (tab.value === 'week') loadWeeks()
  else if (tab.value === 'pay') loadRoster()
  else loadRecords()
}
</script>

<template>
  <div>
    <div class="page-hd">
      <div>
        <h2>在岗确认与日结</h2>
        <p>每周确认一次在岗情况 · 日结的工钱发完登记一笔，本人手机上可查 · 平台不代发工资，这里只做登记留痕</p>
      </div>
      <span class="spacer" />
      <el-button v-if="tab === 'records'" :disabled="recLoading || !records.length" @click="doExport">导出</el-button>
      <el-button @click="refresh">刷新</el-button>
    </div>

    <div class="card tbl-card">
      <div class="toolbar">
        <div class="filter-tabs" role="tablist">
          <button v-for="t in TABS" :key="t.key" type="button" role="tab" :aria-selected="tab === t.key" :class="{ on: tab === t.key }" @click="tab = t.key">{{ t.label }}</button>
        </div>
        <span class="spacer" />
        <template v-if="tab === 'pay'">
          <span class="lbl">发哪天的工钱</span>
          <el-date-picker v-model="payDate" type="date" value-format="YYYY-MM-DD" :clearable="false" :disabled-date="outOfRange" class="w-date" @change="loadRoster" />
        </template>
        <template v-else-if="tab === 'records'">
          <span class="lbl">工钱日期</span>
          <el-date-picker v-model="range" type="daterange" value-format="YYYY-MM-DD" :clearable="false" range-separator="至" start-placeholder="开始" end-placeholder="结束" style="width: 260px; flex: none" @change="loadRecords" />
        </template>
      </div>

      <!-- ============ 每周在岗确认 ============ -->
      <div v-if="tab === 'week'" v-loading="weeksLoading" class="pane">
        <div v-if="weeksError" class="state-box">
          <IconCircleExclamationPoint :size="48" />
          <h4>{{ weeksError }}</h4>
          <el-button @click="loadWeeks">重新加载</el-button>
        </div>
        <template v-else>
          <section v-for="w in weeks" :key="w.weekStart" class="wk" :class="{ 'wk--overdue': !w.current && !w.confirmed && w.headcount > 0 }">
            <div class="wk-hd">
              <h3>{{ weekWord(w) }}</h3>
              <span class="wk-range tnum">{{ md(w.weekStart) }} — {{ md(w.weekEnd) }}</span>
              <span v-if="!w.headcount" class="status-tag status-tag--neutral">没有在职的人</span>
              <span v-else-if="w.confirmed" class="status-tag status-tag--success">已确认</span>
              <span v-else class="status-tag" :class="w.current ? 'status-tag--warning' : 'status-tag--danger'">{{ w.current ? '待确认' : '上周还没确认' }}</span>
              <span class="spacer" />
              <el-button v-if="w.headcount" :type="w.confirmed ? 'default' : 'primary'" @click="confirmWeek(w)">{{ w.confirmed ? '重新确认' : `一键确认${weekWord(w)}全部在岗` }}</el-button>
            </div>
            <p v-if="w.headcount" class="wk-sum">
              <b>{{ w.headcount }}</b> 人在职，<template v-if="w.exceptions.length"><b class="warn">{{ w.exceptions.length }}</b> 人有请假 / 旷工（共 {{ w.absenceDays }} 天）</template><template v-else>没有人标请假 / 旷工</template>
            </p>
            <el-table v-if="w.projects.length" :data="w.projects" size="small" class="wk-tbl">
              <el-table-column label="项目" prop="projectName" min-width="200" />
              <el-table-column label="在职人数" prop="headcount" width="110" align="right" />
              <el-table-column label="确认情况" min-width="220">
                <template #default="{ row }">
                  <span v-if="row.confirmedAt">{{ row.confirmedByName ?? '—' }} · <span class="tnum">{{ fmtDateTime(row.confirmedAt) }}</span></span>
                  <span v-else class="muted">还没确认</span>
                </template>
              </el-table-column>
            </el-table>
            <ul v-if="w.exceptions.length" class="wk-ex">
              <li v-for="x in w.exceptions" :key="x.employmentId">
                <b>{{ x.name }}</b><span v-if="x.employeeNo" class="no tnum">{{ x.employeeNo }}</span><span class="muted">{{ x.projectName }}</span>
                <span class="days">{{ x.days.map(dayText).join('、') }}</span>
              </li>
            </ul>
          </section>
          <div class="notice-bar wk-note">
            <IconInfo :size="16" class="notice-bar-i" />
            <span>确认 = 除了已标请假 / 旷工的人，这一周其余人都在岗。确认只是留痕：在岗天数仍按「入职以来的自然日扣掉请假旷工」计算，不确认也照常计费。有人没来，请先到「人员管理」标请假 / 旷工。</span>
          </div>
        </template>
      </div>

      <!-- ============ 日结发放 ============ -->
      <div v-else-if="tab === 'pay'">
        <div class="paybar">
          <span class="lbl">每人发多少（元）</span>
          <el-input-number v-model="unified" :min="0" :max="maxAmount" :precision="2" :controls="false" placeholder="如 180" class="w-amt" />
          <el-button :disabled="!unified" @click="applyUnified">填给已选的人</el-button>
          <el-checkbox v-if="dailyCount && dailyCount < allRows.length" v-model="onlyDaily" class="only">只看日结岗位（{{ dailyCount }} 人）</el-checkbox>
          <span class="spacer" />
          <span v-if="paidRows.length" class="muted">这天已登记 {{ paidRows.length }} 人，合计 <b class="tnum strong-t">{{ fmtYuan(paidTotal) }}</b></span>
        </div>
        <div v-if="skipped.length" class="blocked-why tbl-tip" role="status">
          <p v-for="s in skipped" :key="s.name">「{{ s.name }}」没登记上：{{ s.reason }}</p>
        </div>
        <el-table ref="table" v-loading="payLoading" :data="payRows" row-key="employmentId" @selection-change="onSelect">
          <el-table-column type="selection" width="44" :selectable="payable" />
          <el-table-column label="员工" min-width="150">
            <template #default="{ row }">
              <div class="strong-t">{{ row.name }}</div>
              <div class="sub tnum">{{ row.employeeNo ? `工号 ${row.employeeNo}` : row.employmentId }}</div>
            </template>
          </el-table-column>
          <el-table-column label="项目 / 岗位" min-width="220">
            <template #default="{ row }">
              <div>{{ row.projectName }}</div>
              <div class="sub">{{ row.jobTitle ?? '—' }}<template v-if="row.dailyJob"> · 日结</template></div>
            </template>
          </el-table-column>
          <el-table-column label="这天状态" width="100">
            <template #default="{ row }"><span class="status-tag" :class="STATE[row.state as DailyPayRow['state']].cls">{{ STATE[row.state as DailyPayRow['state']].text }}</span></template>
          </el-table-column>
          <el-table-column label="要留意" min-width="200">
            <template #default="{ row }">
              <div v-for="w in row.warnings" :key="w" class="warn">{{ w }}</div>
              <div v-if="row.blockReason" class="danger">{{ row.blockReason }}，不能登记</div>
              <span v-if="!row.warnings.length && !row.blockReason" class="muted">—</span>
            </template>
          </el-table-column>
          <el-table-column label="金额（元）" width="200" align="right">
            <template #default="{ row }">
              <template v-if="row.payId">
                <div class="tnum strong-t ok">已登记 {{ fmtYuan(row.paidAmount) }}</div>
                <div class="sub">{{ row.paidByName ?? '' }} <span class="tnum">{{ fmtDateTime(row.paidAt) }}</span></div>
              </template>
              <el-input-number v-else-if="picked.some((x) => x.employmentId === row.employmentId)" v-model="amounts[row.employmentId]" :min="0" :max="maxAmount" :precision="2" :controls="false" placeholder="金额" class="w-amt" :aria-label="`${row.name} 的金额`" />
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="90" align="right" class-name="ops-col">
            <template #default="{ row }">
              <el-button v-if="row.payId && row.canVoid" size="small" type="danger" plain class="btn-reject" @click="voidPay(row.payId, `${row.name} · ${md(payDate)}`, row.paidAmount, loadRoster)">撤销</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <div v-if="payError" class="state-box">
              <IconCircleExclamationPoint :size="48" />
              <h4>{{ payError }}</h4>
              <el-button @click="loadRoster">重新加载</el-button>
            </div>
            <div v-else-if="!payLoading" class="state-box">
              <IconWallet :size="48" />
              <h4>{{ allRows.length ? '这天没有日结岗位的人' : '这天没有在职的人' }}</h4>
              <p>{{ allRows.length ? '取消勾选「只看日结岗位」可以看到全部在职的人' : '换一天看看' }}</p>
              <el-button v-if="allRows.length" type="primary" @click="onlyDaily = false">看全部 {{ allRows.length }} 人</el-button>
            </div>
            <span v-else />
          </template>
        </el-table>
        <div class="submit">
          <span>已选 <b class="tnum">{{ picked.length }}</b> 人，合计 <b class="tnum">{{ fmtYuan(total) }}</b></span>
          <el-input v-model="remark" maxlength="100" placeholder="备注（选填），如：夜班" class="w-remark" />
          <span class="spacer" />
          <el-button type="primary" :disabled="!picked.length" :loading="saving" @click="submitPay">登记发放</el-button>
        </div>
      </div>

      <!-- ============ 日结台账 ============ -->
      <div v-else>
        <div class="recsum">
          <div class="stat"><div class="stat-l">有效登记</div><div class="stat-v tnum">{{ recPaid.length }}<small>笔</small></div></div>
          <div class="stat stat--signal"><div class="stat-l">合计金额</div><div class="stat-v tnum">{{ fmtYuan(recTotal) }}</div></div>
          <div class="stat"><div class="stat-l">涉及人数</div><div class="stat-v tnum">{{ recPeople }}<small>人</small></div></div>
          <div class="stat"><div class="stat-l">已撤销</div><div class="stat-v tnum">{{ recVoided }}<small>笔</small></div></div>
        </div>
        <el-table v-loading="recLoading" :data="pageRecords" row-key="payId">
          <el-table-column label="工钱日期" width="120"><template #default="{ row }"><span class="tnum strong-t">{{ row.workDate }}</span></template></el-table-column>
          <el-table-column label="员工" min-width="140">
            <template #default="{ row }">
              <div class="strong-t">{{ row.name }}</div>
              <div class="sub tnum">{{ row.employeeNo ? `工号 ${row.employeeNo}` : row.employmentId }}</div>
            </template>
          </el-table-column>
          <el-table-column label="项目 / 岗位" min-width="200">
            <template #default="{ row }">
              <div>{{ row.projectName }}</div>
              <div class="sub">{{ row.jobTitle ?? '—' }}</div>
            </template>
          </el-table-column>
          <el-table-column label="金额" width="120" align="right"><template #default="{ row }"><span class="tnum strong-t" :class="{ voided: row.status === 'VOIDED' }">{{ fmtYuan(row.amount) }}</span></template></el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }"><span class="status-tag" :class="row.status === 'PAID' ? 'status-tag--success' : 'status-tag--neutral'">{{ row.status === 'PAID' ? '已登记' : '已撤销' }}</span></template>
          </el-table-column>
          <el-table-column label="登记 / 撤销" min-width="220">
            <template #default="{ row }">
              <div>{{ row.createdByName ?? '—' }} · <span class="tnum">{{ fmtDateTime(row.createdAt) }}</span><template v-if="row.remark"> · {{ row.remark }}</template></div>
              <div v-if="row.status === 'VOIDED'" class="sub">{{ row.voidedByName ?? '—' }} 撤销：{{ row.voidReason }}</div>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="90" align="right" class-name="ops-col">
            <template #default="{ row }">
              <el-button v-if="row.canVoid" size="small" type="danger" plain class="btn-reject" @click="voidPay(row.payId, `${row.name} · ${row.workDate}`, row.amount, loadRecords)">撤销</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <div v-if="recError" class="state-box">
              <IconCircleExclamationPoint :size="48" />
              <h4>{{ recError }}</h4>
              <el-button @click="loadRecords">重新加载</el-button>
            </div>
            <div v-else-if="!recLoading" class="state-box">
              <IconClipboardList :size="48" />
              <h4>这段时间没有日结登记</h4>
              <p>驻场在手机端「日结发放」或这里的「日结发放」页签登记后，会出现在这里</p>
              <el-button type="primary" @click="tab = 'pay'">去登记</el-button>
            </div>
            <span v-else />
          </template>
        </el-table>
        <div v-if="records.length > 0" class="pager">
          <el-pagination v-model:current-page="pg.page" v-model:page-size="pg.pageSize" :total="records.length" :page-sizes="[10, 20, 50]" layout="total, sizes, prev, pager, next" background size="small" @size-change="pg.page = 1" />
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.lbl { font-size: var(--font-size-aux); color: var(--text-2); }
.w-date { width: 150px; }
.w-amt { width: 130px; }
.w-remark { width: 260px; }
.pane { padding: var(--space-4); min-height: 200px; }
.wk { padding: var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-card); }
.wk + .wk { margin-top: var(--space-gap); }
.wk--overdue { border-color: var(--danger-solid); }
.wk-hd { display: flex; align-items: center; gap: var(--space-3); flex-wrap: wrap; }
.wk-hd h3 { font-size: var(--font-size-section); font-weight: var(--font-weight-semibold); color: var(--text-1); }
.wk-range { font-size: var(--font-size-aux); color: var(--text-3); }
.wk-sum { margin-top: var(--space-3); font-size: var(--font-size-body); color: var(--text-2); }
.wk-sum b { font-size: var(--font-size-section); font-weight: var(--font-weight-semibold); color: var(--text-1); }
.wk-sum b.warn { color: var(--warning-text); }
.wk-tbl { margin-top: var(--space-3); }
.wk-ex { margin-top: var(--space-3); padding: var(--space-3) var(--space-4); border-radius: var(--radius-control); background: var(--bg-hover); list-style: none; display: grid; gap: var(--space-2); font-size: var(--font-size-body); }
.wk-ex b { font-weight: var(--font-weight-medium); color: var(--text-1); }
.wk-ex .no, .wk-ex .muted { margin-left: var(--space-2); font-size: var(--font-size-aux); }
.days { margin-left: var(--space-3); color: var(--warning-text); }
.wk-note { margin-top: var(--space-gap); }
.paybar, .submit { display: flex; align-items: center; gap: var(--space-3); flex-wrap: wrap; padding: var(--space-3) var(--space-4); }
.paybar { border-bottom: 1px solid var(--divider); }
.submit { border-top: 1px solid var(--divider); font-size: var(--font-size-body); color: var(--text-2); }
.submit b { font-size: var(--font-size-section); font-weight: var(--font-weight-semibold); color: var(--text-1); }
.only { margin-left: var(--space-2); }
.recsum { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: var(--space-gap); padding: var(--space-4); }
.tbl-tip { margin: var(--space-3) var(--space-4) 0; }
.strong-t { color: var(--text-1); font-weight: var(--font-weight-semibold); }
.sub { margin-top: var(--space-1); font-size: var(--font-size-min); color: var(--text-3); }
.tnum { font-variant-numeric: tabular-nums; white-space: nowrap; }
.muted, .no { color: var(--text-3); }
.warn { color: var(--warning-text); }
.danger { color: var(--danger-text); }
.ok { color: var(--success-text); }
.voided { color: var(--text-3); text-decoration: line-through; }
</style>
