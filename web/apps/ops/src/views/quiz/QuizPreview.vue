<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useDict, type QuizQuestion } from '@shitu/api-client'
import { IconCheck, IconChevronDown, IconChevronLeft, IconInbox } from '@shitu/ui-icons'

/**
 * 求职者答题页（seeker views/match/QuizView.vue）样式的只读预览：按大题翻页，可点选看效果，不保存。
 * 题库 v3（D-65）：同一个大题号的几行小题在同一页；追问小题按出现条件（showIf）跟着前面的选择出现 / 收起；
 * 多选题按「最多选几个」「互斥选项」响应点击；工种选项由在招岗位自动生成的题，预览里列出全部工种。
 * 排法和尺寸照求职者端：白顶栏 → 「第 n / N 题」加细进度条 → 题干 → 大块白卡片选项 → 底部「上一题 / 下一题」。
 */
const props = defineProps<{ questions: QuizQuestion[] }>()
const { options: dictOptions } = useDict()

const groupOf = (q: QuizQuestion) => (q.groupNo && q.groupNo > 0 ? q.groupNo : q.seq)
/** 大题：按大题号归并，页码按大题算 */
const pages = computed(() => {
  const m = new Map<number, QuizQuestion[]>()
  for (const q of props.questions) m.set(groupOf(q), [...(m.get(groupOf(q)) ?? []), q])
  return [...m.entries()].sort((a, b) => a[0] - b[0]).map(([no, rows]) => ({ no, rows }))
})
const idx = ref(0)
watch(
  () => pages.value.length,
  (n) => {
    if (idx.value > n - 1) idx.value = Math.max(0, n - 1)
  },
)
const total = computed(() => pages.value.length)
const page = computed(() => pages.value[idx.value])
const isLast = computed(() => idx.value >= total.value - 1)

/** 预览里点的答案：画像字段 → 选中的编码（单选一个、多选多个） */
const picked = ref<Record<string, string[]>>({})
/** 矩阵题：字段:行编码 → 列；追问：字段:行编码 → 追问选项编码 */
const cells = ref<Record<string, string>>({})
const notes = ref<Record<string, string>>({})
const COLS = ['接受', '不接受', '看情况']
// 题目变了（编辑中）：清掉已经不存在的选项，避免追问一直显示
watch(
  () => props.questions.map((q) => q.profileField + ':' + q.options.map((o) => o.code).join(',')).join('|'),
  () => {
    picked.value = {}
    cells.value = {}
    notes.value = {}
  },
)

/** 工种选项由在招岗位自动生成的题：预览列出全部工种（不含「其他」，它在固定选项里），后面接库里的固定选项 */
function optionsOf(q: QuizQuestion) {
  if (q.config?.dynamic !== 'JOB_TAGS') return q.options
  const fixed = new Set(q.options.map((o) => o.code))
  const tags = dictOptions('JobType')
    .filter((t) => !fixed.has(t.value))
    .map((t) => ({ code: t.value, label: t.label }) as QuizQuestion['options'][number])
  return [...tags, ...q.options]
}

/** 这行小题出不出现：依赖的题没答时，有「选了才出现」的不出现，只有「选了就不出现」的出现 */
function visible(q: QuizQuestion, depth = 0): boolean {
  const s = q.config?.showIf
  if (!s?.field) return true
  const target = props.questions.find((x) => x.profileField === s.field)
  // 依赖的题自己都没出现：这道也不出现（depth 防止编辑中配出互相依赖时死循环）
  if (target && depth < 8 && !visible(target, depth + 1)) return false
  const ans = picked.value[s.field] ?? []
  if (s.codes?.length && !s.codes.some((c) => ans.includes(c))) return false
  if (s.notCodes?.length && s.notCodes.some((c) => ans.includes(c))) return false
  return true
}
const rows = computed(() => (page.value?.rows ?? []).filter(visible))

const KIND: Record<string, string> = { JUDGE: '先确定大方向', CHOICE: '选一个最符合的', NUMBER: '填个数字', MATRIX: '每一行选一个', MULTI: '可以选多个', AREA: '选一下地方' }
const kindText = computed(() => KIND[rows.value[0]?.questionType ?? 'CHOICE'] ?? '')

const isOn = (q: QuizQuestion, code: string) => (picked.value[q.profileField] ?? []).includes(code)
function pick(q: QuizQuestion, code: string) {
  picked.value = { ...picked.value, [q.profileField]: [code] }
}
/** 多选：互斥选项选了就只留它；选别的会把互斥选项去掉；到了上限不能再加 */
const multiTip = ref('')
function toggle(q: QuizQuestion, code: string) {
  const cur = picked.value[q.profileField] ?? []
  const ex = q.config?.exclusive ?? []
  multiTip.value = ''
  let next: string[]
  if (cur.includes(code)) next = cur.filter((c) => c !== code)
  else if (ex.includes(code)) next = [code]
  else {
    const rest = cur.filter((c) => !ex.includes(c))
    if (q.config?.maxPick && rest.length >= q.config.maxPick) {
      multiTip.value = `最多选 ${q.config.maxPick} 个`
      return
    }
    next = [...rest, code]
  }
  picked.value = { ...picked.value, [q.profileField]: next }
}
function pickCell(q: QuizQuestion, row: string, col: string) {
  cells.value = { ...cells.value, [q.profileField + ':' + row]: col }
}
function pickNote(q: QuizQuestion, row: string, code: string) {
  notes.value = { ...notes.value, [q.profileField + ':' + row]: code }
}
function prev() {
  multiTip.value = ''
  if (idx.value > 0) idx.value--
}
function next() {
  multiTip.value = ''
  if (!isLast.value) idx.value++
}
</script>

<template>
  <div class="phone">
    <div class="screen">
      <div class="nav">
        <button type="button" class="nav-back" :disabled="idx === 0" aria-label="上一题" @click="prev"><IconChevronLeft :size="22" /></button>
        <div class="nav-t">AI 问薪</div>
        <span class="nav-act" aria-hidden="true">退出</span>
      </div>
      <div v-if="page" class="pad">
        <div class="prog-t"><b>第 {{ idx + 1 }} / {{ total }} 题</b><span>{{ kindText }}</span></div>
        <div class="prog" role="progressbar" aria-valuemin="0" :aria-valuemax="total" :aria-valuenow="idx + 1">
          <i :style="{ width: ((idx + 1) / total) * 100 + '%' }"></i>
        </div>
        <section v-for="(q, k) in rows" :key="q.seq" class="sub-q" :class="{ follow: k > 0 }">
          <h1 class="stem">{{ q.stem || '（未填写题干）' }}</h1>
          <p v-if="q.hint" class="stem-d">{{ q.hint }}</p>
          <div v-if="q.questionType === 'NUMBER' && q.config?.input === 'BIRTH_YM'" class="area">
            <div class="area-sel"><span>点这里选出生的年和月</span><IconChevronDown :size="18" /></div>
            <p class="num-tip">选好后自动换算成年龄（{{ q.config?.min ?? '?' }}–{{ q.config?.max ?? '?' }} 岁），只保存年龄</p>
          </div>
          <div v-else-if="q.questionType === 'NUMBER'" class="num">
            <span class="num-btn">−</span>
            <span class="num-box"><span class="num-ph">比如 28</span><span v-if="q.config?.unit" class="num-unit">{{ q.config.unit }}</span></span>
            <span class="num-btn">+</span>
            <p class="num-tip">填 {{ q.config?.min ?? '?' }}–{{ q.config?.max ?? '?' }} {{ q.config?.unit ?? '' }}之间的数</p>
          </div>
          <div v-else-if="q.questionType === 'AREA'" class="area">
            <div v-for="a in ['省', '市', '区 / 县']" :key="a" class="area-sel"><span>选择{{ a }}</span><IconChevronDown :size="18" /></div>
          </div>
          <div v-else-if="q.questionType === 'MATRIX'" class="mtx">
            <div v-for="r in q.options" :key="r.code" class="mrow">
              <div class="mrow-t">{{ r.label || '（未填写行文字）' }}<span v-if="r.sub" class="sub">{{ r.sub }}</span></div>
              <div class="mcells">
                <button v-for="c in COLS" :key="c" type="button" class="mcell" :class="{ sel: cells[q.profileField + ':' + r.code] === c }" @click="pickCell(q, r.code, c)">{{ c }}</button>
              </div>
              <template v-if="cells[q.profileField + ':' + r.code] === '看情况' && q.config?.followUp">
                <div v-if="q.config.followUpOptions?.length" class="mfu">
                  <div class="mfu-t">{{ q.config.followUp }}</div>
                  <div class="mfu-opts">
                    <button
                      v-for="f in q.config.followUpOptions"
                      :key="f.code"
                      type="button"
                      class="mfu-opt"
                      :class="{ sel: notes[q.profileField + ':' + r.code] === f.code }"
                      @click="pickNote(q, r.code, f.code)"
                    >{{ f.label || '（未填写）' }}</button>
                  </div>
                </div>
                <div v-else class="mnote">{{ q.config.followUp }}（可不填）</div>
              </template>
            </div>
          </div>
          <div v-else-if="q.questionType === 'MULTI'" class="opts" role="group" :aria-label="q.stem">
            <p v-if="q.config?.dynamic === 'JOB_TAGS'" class="dyn">预览里列出了全部工种；求职者实际只看到当前有在招岗位的工种。</p>
            <button
              v-for="o in optionsOf(q)"
              :key="o.code"
              type="button"
              class="qopt"
              role="checkbox"
              :aria-checked="isOn(q, o.code)"
              :class="{ sel: isOn(q, o.code) }"
              @click="toggle(q, o.code)"
            >
              <span class="flex1">{{ o.label || '（未填写选项文字）' }}<span v-if="o.sub" class="sub">{{ o.sub }}</span></span>
              <IconCheck v-if="isOn(q, o.code)" :size="20" :stroke-width="2.25" />
            </button>
            <p v-if="multiTip" class="dyn warn" role="status">{{ multiTip }}</p>
          </div>
          <div v-else class="opts" role="radiogroup" :aria-label="q.stem">
            <button
              v-for="o in q.options"
              :key="o.code"
              type="button"
              class="qopt"
              role="radio"
              :aria-checked="isOn(q, o.code)"
              :class="{ sel: isOn(q, o.code) }"
              @click="pick(q, o.code)"
            >
              <span class="flex1">
                {{ o.label || '（未填写选项文字）' }}
                <span v-if="o.sub" class="sub">{{ o.sub }}</span>
                <span v-if="o.needRegion" class="sub">选择后需选择城市</span>
              </span>
              <IconCheck v-if="isOn(q, o.code)" :size="20" :stroke-width="2.25" />
            </button>
          </div>
        </section>
        <p v-if="page.rows.length > rows.length" class="more">这道大题还有 {{ page.rows.length - rows.length }} 行追问，选了对应的选项才出现</p>
      </div>
      <div v-else class="empty">
        <IconInbox :size="48" :stroke-width="1.5" />
        <div class="empty-t">暂时没有题目</div>
        <div class="empty-d">左边新增题目后在这里预览</div>
      </div>
      <div class="bottom">
        <button type="button" class="btn prev" :disabled="idx === 0" @click="prev">上一题</button>
        <button type="button" class="btn btn--primary next" :disabled="!total" @click="next">
          {{ isLast ? '看看有哪些活' : '下一题' }}
        </button>
      </div>
    </div>
  </div>
</template>

<style scoped>
/* 手机端的字号、圆角、间距：取值同 @shitu/ui-tokens 的 vant-theme.css（后台的同名变量是 element-theme.css 的桌面取值） */
/* 手机端的字号、圆角、间距：取 tokens.css 的 --mobile-*（和 vant-theme.css 同一来源；后台的同名变量是 element-theme.css 的桌面取值） */
.phone {
  --font-size-title: var(--mobile-font-size-title);
  --font-size-body: var(--mobile-font-size-body);
  --radius-card: var(--mobile-radius-card);
  --radius-control: var(--mobile-radius-control);
  --space-page: var(--space-4);
  width: 100%;
  max-width: 336px;
  margin: 0 auto;
  padding: var(--space-2);
  border: 1px solid var(--border);
  /* 外框圆角 = 屏幕圆角 + 外框内边距，两圈同心 */
  border-radius: calc(var(--radius-card) + var(--space-2));
  background: var(--bg-card);
  box-shadow: var(--shadow-card);
}
/* 矮屏（1280×800）上整台手机仍放得进吸顶区 */
.screen { height: min(620px, calc(100vh - 260px)); border-radius: var(--radius-card); overflow: hidden; background: var(--bg-page); display: flex; flex-direction: column; }
/* 顶栏：白底、高 44、标题居中 17px / 600、左侧返回、下边 1px 分隔线（同 van-nav-bar） */
.nav { position: relative; flex: none; height: var(--mobile-nav-height); display: flex; align-items: center; justify-content: space-between; padding: 0 var(--space-4); background: var(--bg-card); border-bottom: 1px solid var(--border); }
.nav-back { display: grid; place-items: center; width: var(--mobile-control-height); height: var(--mobile-control-height); margin-left: calc(-1 * var(--space-3)); padding: 0; border: 0; background: none; color: var(--text-1); cursor: pointer; }
.nav-back:disabled { color: var(--text-placeholder); cursor: default; }
.nav-t { position: absolute; left: 50%; transform: translateX(-50%); font-size: var(--mobile-nav-title-size); font-weight: var(--font-weight-semibold); color: var(--text-1); }
.nav-act { font-size: var(--font-size-body); font-weight: var(--font-weight-medium); color: var(--primary-text); }
.pad { flex: 1; overflow: auto; padding: var(--space-page); }
.prog-t { display: flex; align-items: baseline; justify-content: space-between; gap: var(--space-2); font-size: var(--font-size-aux); color: var(--text-3); }
.prog-t b { font-size: var(--font-size-body); font-weight: var(--font-weight-medium); color: var(--text-1); }
.prog { height: 4px; margin-top: var(--space-2); border-radius: var(--radius-tag); background: var(--border); overflow: hidden; }
.prog i { display: block; height: 100%; border-radius: var(--radius-tag); background: var(--primary); transition: width .3s; }
.stem { margin: var(--space-6) 0 0; font-size: var(--font-size-title); font-weight: var(--font-weight-semibold); line-height: 26px; color: var(--text-1); word-break: break-all; }
.stem-d { margin: var(--space-1) 0 0; font-size: var(--font-size-aux); line-height: 20px; color: var(--text-3); }
.opts { display: grid; gap: var(--space-3); margin-top: var(--space-4); }
/* 选项：同 seeker styles/app.css 的 .qopt */
.qopt { display: flex; align-items: center; gap: var(--space-3); width: 100%; min-height: 52px; padding: var(--space-3) var(--space-4); text-align: left; background: var(--bg-card); border: 1px solid var(--border); border-radius: var(--radius-card); font-family: inherit; font-size: var(--font-size-section); font-weight: var(--font-weight-medium); line-height: 24px; color: var(--text-1); cursor: pointer; transition: border-color .15s, background .15s; }
.qopt:active { background: var(--bg-hover); }
.qopt.sel { border-color: var(--primary); background: var(--primary-bg); color: var(--primary-text); }
.qopt > svg { flex: none; color: var(--primary); }
.flex1 { flex: 1; min-width: 0; word-break: break-all; }
.sub { display: block; font-size: var(--font-size-aux); font-weight: var(--font-weight-regular); line-height: 20px; color: var(--text-3); }
.qopt.sel .sub { color: var(--primary-text); }
.num { display: grid; grid-template-columns: 52px 1fr 52px; gap: var(--space-2); margin-top: var(--space-5); }
.num-btn { display: grid; place-items: center; min-height: 52px; border: 1px solid var(--border); border-radius: var(--radius-card); background: var(--bg-card); font-size: 22px; color: var(--text-1); }
.num-box { display: flex; align-items: center; justify-content: center; gap: var(--space-1); border: 1px solid var(--primary); border-radius: var(--radius-card); background: var(--bg-card); }
.num-ph { color: var(--text-3); }
.num-unit { color: var(--text-2); }
.num-tip { grid-column: 1 / -1; margin: 0; font-size: var(--font-size-aux); color: var(--text-3); text-align: center; }
.mtx { display: grid; gap: var(--space-2); margin-top: var(--space-4); }
.mrow { padding: var(--space-2) var(--space-3); background: var(--bg-card); border: 1px solid var(--border); border-radius: var(--radius-card); }
.mrow-t { font-size: var(--font-size-body); font-weight: var(--font-weight-medium); color: var(--text-1); }
.mcells { display: grid; grid-template-columns: repeat(3, 1fr); gap: var(--space-1); margin-top: var(--space-2); }
.mcell { min-height: 40px; border: 1px solid var(--border); border-radius: var(--radius-control); background: var(--bg-card); font-family: inherit; font-size: var(--font-size-aux); color: var(--text-1); cursor: pointer; }
.mcell.sel { border-color: var(--primary); background: var(--primary-bg); color: var(--primary-text); }
.mnote { margin-top: var(--space-2); padding: var(--space-1) var(--space-2); border-radius: var(--radius-control); background: var(--bg-page); font-size: var(--font-size-aux); color: var(--text-3); }
/* 同一大题里的追问小题：和上一小题隔开一条线 */
.sub-q.follow { margin-top: var(--space-5); padding-top: var(--space-1); border-top: 1px solid var(--divider); }
.sub-q.follow .stem { margin-top: var(--space-4); font-size: var(--font-size-section); }
.dyn { margin: 0; font-size: var(--font-size-aux); line-height: 20px; color: var(--text-3); }
.dyn.warn { color: var(--warning-text); }
.more { margin: var(--space-4) 0 0; font-size: var(--font-size-aux); line-height: 20px; color: var(--text-3); text-align: center; }
.area { display: grid; gap: var(--space-3); margin-top: var(--space-4); }
.area-sel, .area-in { display: flex; align-items: center; justify-content: space-between; min-height: 52px; padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-card); background: var(--bg-card); font-size: var(--font-size-section); color: var(--text-3); }
.mfu { margin-top: var(--space-2); padding: var(--space-2); border-radius: var(--radius-control); background: var(--bg-page); }
.mfu-t { font-size: var(--font-size-aux); color: var(--text-2); }
.mfu-opts { display: grid; grid-template-columns: repeat(2, 1fr); gap: var(--space-1); margin-top: var(--space-2); }
.mfu-opt { min-height: 40px; padding: 0 var(--space-1); border: 1px solid var(--border); border-radius: var(--radius-control); background: var(--bg-card); font-family: inherit; font-size: var(--font-size-aux); color: var(--text-1); cursor: pointer; }
.mfu-opt.sel { border-color: var(--primary); background: var(--primary-bg); color: var(--primary-text); }
.empty { flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: var(--space-2); padding: var(--space-6); color: var(--text-3); text-align: center; }
.empty-t { font-size: var(--font-size-section); font-weight: var(--font-weight-semibold); color: var(--text-1); }
.empty-d { font-size: var(--font-size-aux); }
/* 底部通栏：白底、上边框，「上一题」占 1 份、「下一题」占 2 份，按钮高 48（同 van-button size="large"） */
.bottom { flex: none; display: flex; gap: var(--space-3); padding: var(--space-2) var(--space-page); background: var(--bg-card); border-top: 1px solid var(--border); }
.btn { height: var(--mobile-bottom-bar-button-height); padding: 0 var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-control); background: var(--bg-card); font-family: inherit; font-size: var(--font-size-section); color: var(--text-1); cursor: pointer; white-space: nowrap; }
.btn--primary { border-color: var(--primary); background: var(--primary); color: var(--text-on-primary); }
.btn:disabled { opacity: .5; cursor: not-allowed; }
.prev { flex: 1; }
.next { flex: 2; }
</style>
