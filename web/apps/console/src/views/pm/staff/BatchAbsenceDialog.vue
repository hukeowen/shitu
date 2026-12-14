<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { errorMessage, tenantApi, type AbsenceBatchResult, type StaffRow } from '@shitu/api-client'
import { addDays, shNow, ymd } from '@/utils/time'

/** 批量请假 / 旷工（D-64 的电脑端入口）：表格里勾选的多个人 × 多天一次标完；标不上的逐条说明 */
const props = defineProps<{ rows: StaffRow[] }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ done: [] }>()

const form = reactive({ dates: [] as string[], type: 'LEAVE' as 'LEAVE' | 'ABSENT', remark: '' })
const saving = ref(false)
const why = ref('')
const result = ref<AbsenceBatchResult | null>(null)
let names = new Map<string, string>()

const today = () => ymd(shNow())
const outOfRange = (d: Date) => ymd(d) > today() || ymd(d) < ymd(addDays(shNow(), -31))
const typeText = computed(() => (form.type === 'LEAVE' ? '请假' : '旷工'))
const who = computed(() => `${props.rows.slice(0, 5).map((r) => r.name).join('、')}${props.rows.length > 5 ? ` 等 ${props.rows.length} 人` : ''}`)

watch(visible, (v) => {
  if (!v) return
  form.dates = [today()]
  form.type = 'LEAVE'
  form.remark = ''
  why.value = ''
  result.value = null
})

async function submit() {
  if (saving.value) return
  if (!form.dates?.length) return void ElMessage.warning('请选择日期')
  if (form.dates.length > 31) return void ElMessage.warning('一次最多选 31 天')
  saving.value = true
  why.value = ''
  names = new Map(props.rows.map((x) => [x.employmentId, x.employeeNo ? `${x.name}（${x.employeeNo}）` : x.name]))
  try {
    const r = await tenantApi.markAbsenceBatch(props.rows.map((x) => x.employmentId), [...form.dates].sort(), form.type, form.remark.trim() || undefined)
    emit('done')
    if (r.skipped.length) {
      result.value = r
    } else {
      ElMessage.success(`已标记 ${r.marked} 人天`)
      visible.value = false
    }
  } catch (e) {
    why.value = errorMessage(e, '标记失败，请稍后重试')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" title="批量标记请假 / 旷工" width="520px" :close-on-click-modal="false" destroy-on-close>
    <template v-if="result">
      <p class="res-t">已标记 {{ result.marked }} 人天，有 {{ result.skipped.length }} 条没标上：</p>
      <el-table :data="result.skipped" size="small" max-height="320">
        <el-table-column label="员工" min-width="140"><template #default="{ row }">{{ names.get(row.employmentId) ?? row.employmentId }}</template></el-table-column>
        <el-table-column label="日期" prop="date" width="110" />
        <el-table-column label="原因" prop="reason" min-width="140" />
      </el-table>
    </template>
    <el-form v-else label-width="72px" @submit.prevent>
      <el-form-item label="人员">
        <span>已选 {{ rows.length }} 人：{{ who }}</span>
      </el-form-item>
      <el-form-item label="日期" required>
        <el-date-picker v-model="form.dates" type="dates" value-format="YYYY-MM-DD" placeholder="可以选多天" :disabled-date="outOfRange" style="width: 100%" />
      </el-form-item>
      <el-form-item label="类型" required>
        <el-radio-group v-model="form.type">
          <el-radio value="LEAVE">请假</el-radio>
          <el-radio value="ABSENT">旷工</el-radio>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="备注">
        <el-input v-model="form.remark" maxlength="100" placeholder="选填，如：停线放假" />
      </el-form-item>
      <p class="tip">这些天不算在岗，会少算在岗天数，影响预支和计费。之前标过的同一天，会改成这次的「{{ typeText }}」。只能标近 31 天；入职前的日期、已离职的人会自动跳过并告诉你。</p>
      <p v-if="why" class="msgbox-why" role="alert">没有标记成功：{{ why }}</p>
    </el-form>
    <template #footer>
      <el-button v-if="result" type="primary" @click="visible = false">知道了</el-button>
      <template v-else>
        <el-button :disabled="saving" @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">给 {{ rows.length }} 人标记{{ typeText }}</el-button>
      </template>
    </template>
  </el-dialog>
</template>

<style scoped>
.tip { font-size: var(--font-size-aux); line-height: 20px; color: var(--text-3); }
.res-t { margin-bottom: var(--space-3); font-size: var(--font-size-body); font-weight: var(--font-weight-medium); color: var(--warning-text); }
</style>
