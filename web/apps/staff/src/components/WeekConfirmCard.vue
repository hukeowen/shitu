<script setup lang="ts">
import { computed, ref, shallowRef } from 'vue'
import { showConfirmDialog, showSuccessToast, showToast } from 'vant'
import { errorMessage, tenantApi, type DutyWeek } from '@shitu/api-client'
import { IconChevronRight, IconCircleCheck, IconClipboardList } from '@shitu/ui-icons'
import { fmtTime, parseLocal } from '@/utils/time'

/**
 * 每周在岗确认（D-67）：一键确认「这一周除了已标请假 / 旷工的，其余人都在岗」。
 * 上周还没确认的排在前面并标红；都确认过了只留一行小字。没有在职的人、或没有权限时整块不显示。
 */
const weeks = shallowRef<DutyWeek[]>([])
const saving = ref('')
const open = ref(false)

async function load() {
  try {
    weeks.value = await tenantApi.dutyWeeks()
  } catch {
    weeks.value = []
  }
}
void load()
defineExpose({ load })

const last = computed(() => weeks.value.find((w) => !w.current && w.headcount > 0 && !w.confirmed))
const cur = computed(() => weeks.value.find((w) => w.current && w.headcount > 0))
/** 要处理的那一周：上周没确认的优先 */
const todo = computed(() => last.value ?? (cur.value && !cur.value.confirmed ? cur.value : undefined))
const done = computed(() => (!todo.value && cur.value?.confirmed ? cur.value : undefined))
const overdue = computed(() => !!todo.value && !todo.value.current)
const word = (w: DutyWeek) => (w.current ? '本周' : '上周')
const md = (v: string) => {
  const d = parseLocal(v)
  return d ? `${d.getMonth() + 1}月${d.getDate()}日` : v
}
const WEEKDAY = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
const dayText = (d: { date: string; type: string }) => `${WEEKDAY[parseLocal(d.date)?.getDay() ?? 0]}${d.type === 'ABSENT' ? '旷工' : '请假'}`
const absentPeople = computed(() => todo.value?.exceptions.length ?? 0)
const shown = computed(() => (open.value ? todo.value?.exceptions : todo.value?.exceptions.slice(0, 3)) ?? [])
const doneBy = computed(() => {
  const p = done.value?.projects.find((x) => x.confirmedAt)
  return p ? `${p.confirmedByName ?? ''} ${fmtTime(p.confirmedAt)}`.trim() : ''
})

async function confirm(w: DutyWeek) {
  if (saving.value) return
  const n = w.exceptions.length
  try {
    await showConfirmDialog({
      title: `确认${word(w)}全部在岗`,
      message:
        `${md(w.weekStart)} 到 ${md(w.weekEnd)}，一共 ${w.headcount} 人。\n` +
        (n ? `其中 ${n} 人标了请假 / 旷工（共 ${w.absenceDays} 天），其余的人这一周都算在岗。` : '没有人标请假 / 旷工，所有人这一周都算在岗。') +
        '\n\n在岗天数关系到预支和计费。有人没来还没标的，请先去标记再确认。',
      messageAlign: 'left',
      confirmButtonText: '确认全部在岗',
      cancelButtonText: '先去标记',
    })
  } catch {
    return
  }
  saving.value = w.weekStart
  try {
    const r = await tenantApi.confirmDutyWeek(w.weekStart)
    showSuccessToast(`已确认 ${r.headcount} 人`)
    await load()
  } catch (e) {
    showToast(errorMessage(e, '确认失败，请稍后重试'))
  } finally {
    saving.value = ''
  }
}
</script>

<template>
  <section v-if="todo" class="acard wk" :class="{ 'wk--overdue': overdue }" aria-label="每周在岗确认" data-testid="week-confirm">
    <div class="wk-hd">
      <IconClipboardList :size="22" class="wk-ic" />
      <h3>{{ overdue ? '上周在岗还没确认' : '本周在岗确认' }}</h3>
      <span class="wk-range">{{ md(todo.weekStart) }}—{{ md(todo.weekEnd) }}</span>
    </div>
    <p class="wk-sum">
      <b>{{ todo.headcount }}</b> 人在职<template v-if="absentPeople">，其中 <b class="warn">{{ absentPeople }}</b> 人有请假 / 旷工</template
      ><template v-else>，没有人标请假 / 旷工</template>
    </p>
    <ul v-if="shown.length" class="wk-ex">
      <li v-for="x in shown" :key="x.employmentId">
        <b>{{ x.name }}</b><span v-if="x.employeeNo" class="no">{{ x.employeeNo }}</span>
        <span class="days">{{ x.days.map(dayText).join('、') }}</span>
      </li>
    </ul>
    <button v-if="absentPeople > 3" type="button" class="wk-more" @click="open = !open">{{ open ? '收起' : `查看全部 ${absentPeople} 人` }}</button>
    <van-button type="primary" size="large" block :loading="saving === todo.weekStart" loading-text="确认中…" data-testid="week-confirm-go" @click="confirm(todo)">
      一键确认{{ word(todo) }}全部在岗
    </van-button>
    <router-link to="/employees" class="wk-link">有人没来？先去标请假 / 旷工<IconChevronRight :size="16" /></router-link>
  </section>
  <section v-else-if="done" class="acard wk-done" aria-label="每周在岗确认" data-testid="week-confirmed">
    <IconCircleCheck :size="20" class="ok" />
    <p class="flex1">本周在岗已确认<span v-if="doneBy"> · {{ doneBy }}</span></p>
    <button type="button" class="wk-again" :disabled="!!saving" @click="confirm(done)">重新确认</button>
  </section>
</template>

<style scoped>
.wk { display: grid; gap: var(--space-3); }
.wk--overdue { outline: 2px solid var(--danger-solid); outline-offset: -2px; }
.wk-hd { display: flex; align-items: center; gap: var(--space-2); }
.wk-ic { flex: none; color: var(--primary); }
.wk--overdue .wk-ic, .wk--overdue h3 { color: var(--danger-text); }
.wk-hd h3 { flex: 1; min-width: 0; font-size: var(--font-size-section); font-weight: var(--font-weight-semibold); line-height: 24px; color: var(--text-1); }
.wk-range { flex: none; font-size: var(--font-size-aux); color: var(--text-3); }
.wk-sum { font-size: var(--font-size-body); line-height: 24px; color: var(--text-2); }
.wk-sum b { font-size: var(--font-size-title); font-weight: var(--font-weight-semibold); color: var(--text-1); }
.wk-sum b.warn { color: var(--warning-text); }
.wk-ex { display: grid; gap: var(--space-2); padding: var(--space-3); border-radius: var(--radius-control); background: var(--bg-page); list-style: none; }
.wk-ex li { font-size: var(--font-size-body); line-height: 22px; color: var(--text-1); }
.wk-ex b { font-weight: var(--font-weight-medium); }
.no { margin-left: var(--space-2); font-family: var(--font-mono); font-size: var(--font-size-aux); color: var(--text-3); }
.days { margin-left: var(--space-2); color: var(--warning-text); }
.wk-more, .wk-again { min-height: 44px; padding: 0; border: 0; background: none; font-size: var(--font-size-body); color: var(--primary-text); }
.wk-more { justify-self: start; margin: calc(var(--space-2) * -1) 0; }
.wk-link { display: inline-flex; align-items: center; justify-content: center; gap: 2px; min-height: 44px; margin: calc(var(--space-2) * -1) 0; font-size: var(--font-size-body); color: var(--primary-text); text-decoration: none; }
.wk-done { display: flex; align-items: center; gap: var(--space-2); padding-top: var(--space-1); padding-bottom: var(--space-1); }
.wk-done p { font-size: var(--font-size-body); line-height: 22px; color: var(--text-2); }
.ok { flex: none; color: var(--success-text); }
.wk-again { flex: none; }
</style>
