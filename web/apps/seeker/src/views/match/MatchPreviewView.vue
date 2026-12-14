<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { useDict, type MatchPreviewCard } from '@shitu/api-client'
import { IconBuildingComplex, IconCircleExclamationPoint, IconInbox, IconLock, IconMapPin } from '@shitu/ui-icons'
import AppBar from '@/components/AppBar.vue'
import MatchWhy from '@/components/MatchWhy.vue'
import { useMatchSession } from '@/composables/useMatchSession'
import { useQuizEdit } from '@/composables/useQuizEdit'
import { useChannelStore } from '@/stores/channel'
import { factChips, perkTags } from '@/utils/facts'
import { fmtSalary } from '@/utils/format'

/**
 * 没登录时的预览结果（D-62 先答题后登录，D-65）：给看岗位名、到手工资、三档匹配度、岗位事实标签、城市、
 * 为什么推荐和风险提示；公司名、地址、名额登录后才显示。
 * 点「看完整岗位 / 报名」→ 手机号登录 → /match/continue 用同一份答案跑正式匹配 → 正常的匹配结果页。
 */
const router = useRouter()
const { label } = useDict()
const { auth, match } = useMatchSession()
const channel = useChannelStore()
const { editAnswers } = useQuizEdit()

// 已登录的人不看预览，直接看正式结果
if (auth.isLoggedIn) void router.replace('/match/result')

const preview = computed(() => match.preview)
const results = computed(() => (preview.value?.results ?? []).slice(0, 3))
/** 本次匹配用到的默认做法（如「先按一周内可到岗推荐」），列表上方统一说一次 */
const notes = computed(() => preview.value?.defaultNotes ?? [])
const cardNotes = (j: MatchPreviewCard) => (j.defaultNotes ?? []).filter((n) => !notes.value.includes(n))
/** 扫公司二维码进来的人本来就知道是哪家公司：卡片直接写这家公司，只把地址、名额留到登录后 */
const knownFirm = computed(() => (preview.value?.privateScope ? channel.inviter ?? null : null))
const scopeText = computed(() => (preview.value?.privateScope ? `${channel.inviter ?? '邀请你的劳务公司'}在招的岗位` : '全平台在招的岗位'))

function goLogin() {
  match.keepForLogin()
  void router.push({ path: '/login', query: { redirect: '/match/continue' } })
}
</script>

<template>
  <div class="preview">
    <AppBar title="先看看有哪些活" fallback="/" :on-back="() => router.replace('/')" />

    <div v-if="!preview" class="state-block">
      <IconInbox :size="48" :stroke-width="1.5" />
      <div class="state-block-t">还没有结果</div>
      <div class="state-block-d">先答 7 道题，看看有哪些活</div>
      <van-button type="primary" @click="router.replace('/match')">开始答题</van-button>
    </div>

    <div v-else-if="preview.matched && results.length" class="pad stack">
      <header class="hd">
        <h1>有 {{ results.length }} 个活跟你对得上</h1>
        <p>找的是{{ scopeText }} · 登录后看完整信息再报名</p>
      </header>

      <section v-if="notes.length" class="dnotes" data-testid="default-notes">
        <IconCircleExclamationPoint :size="18" />
        <div class="flex1">
          <p v-for="n in notes" :key="n">{{ n }}</p>
        </div>
      </section>

      <article v-for="j in results" :key="j.rank" class="acard jc" data-testid="job-card">
        <div class="jc-hd">
          <h3>{{ j.title }}</h3>
          <span v-if="j.matchLevel" class="status-tag" :class="{ 'status-tag--info': j.matchLevel === 'HIGH' }" data-testid="match-level">{{ label('MatchLevel', j.matchLevel) }}</span>
        </div>
        <p class="salary"><b>{{ fmtSalary(j.salaryMin, j.salaryMax) }}</b><span>元/月（综合）</span></p>
        <p v-if="perkTags(j.facts, label).length" class="perk"><span v-for="t in perkTags(j.facts, label)" :key="t" class="chip-perk" data-testid="pay-tag">{{ t }}</span></p>
        <ul v-if="factChips(j.facts, label).length" class="chips">
          <li v-for="c in factChips(j.facts, label)" :key="c" class="chip">{{ c }}</li>
        </ul>
        <ul class="facts">
          <li v-if="j.city"><IconMapPin :size="18" />{{ j.city }}<template v-if="j.district && j.district !== j.city"> {{ j.district }}</template></li>
        </ul>
        <MatchWhy :reason="j.reason" :risks="j.risks" :notes="cardNotes(j)" />
        <p class="firm">
          <IconBuildingComplex :size="16" />
          <span>{{ knownFirm ?? j.companyHint }}<span class="lock"><IconLock :size="12" />{{ knownFirm ? '地址、名额登录后显示' : '公司名、地址、名额登录后显示' }}</span></span>
        </p>
        <van-button block :type="j.rank === 1 ? 'primary' : 'default'" :class="{ second: j.rank !== 1 }" @click="goLogin">看完整岗位 / 报名</van-button>
      </article>

      <p class="fine">登录后会按你的账号重新确认岗位和名额，结果可能略有不同。</p>
      <van-button block data-testid="edit-answers" @click="editAnswers(undefined, true)">不满意，改答案再找一次</van-button>
      <div class="page-bottom-gap"></div>
    </div>

    <!-- 没有对得上的岗位：不拿不合适的岗位凑数，给几个出路 -->
    <div v-else class="pad stack">
      <section class="acard">
        <div class="state-block none">
          <IconCircleExclamationPoint :size="48" :stroke-width="1.5" />
          <div class="state-block-t">暂时没有对得上的岗位</div>
          <div class="state-block-d">可以把条件放宽一点再找一次，已经答过的不用重填。</div>
          <div class="state-block-d">也可以登录，让专属顾问帮你找。</div>
        </div>
      </section>
      <section v-if="notes.length" class="dnotes" data-testid="default-notes">
        <IconCircleExclamationPoint :size="18" />
        <div class="flex1">
          <p v-for="n in notes" :key="n">{{ n }}</p>
        </div>
      </section>
      <div class="relax">
        <van-button type="primary" size="large" block data-testid="relax-salary" @click="editAnswers('salary_floor', true)">放宽工资要求</van-button>
        <van-button size="large" block data-testid="relax-commute" @click="editAnswers('commute', true)">放宽通勤</van-button>
        <van-button size="large" block data-testid="redo-quiz" @click="editAnswers(undefined, true)">重新答题</van-button>
        <van-button size="large" block @click="goLogin">登录 / 注册</van-button>
      </div>
      <div class="page-bottom-gap"></div>
    </div>
  </div>
</template>

<style scoped>
.preview { min-height: 100vh; }
.hd h1 { font-size: var(--font-size-title); font-weight: var(--font-weight-semibold); line-height: 26px; color: var(--text-1); }
.hd p { margin-top: 2px; font-size: var(--font-size-aux); line-height: 20px; color: var(--text-3); }
.jc-hd { display: flex; align-items: flex-start; justify-content: space-between; gap: var(--space-3); }
.jc-hd h3 { min-width: 0; font-size: var(--font-size-title); font-weight: var(--font-weight-semibold); line-height: 26px; color: var(--text-1); }
.jc-hd .status-tag { flex: none; margin-top: 2px; }
.facts { display: flex; flex-wrap: wrap; gap: var(--space-1) var(--space-5); margin-top: var(--space-3); font-size: var(--font-size-body); color: var(--text-1); }
.facts li { display: flex; align-items: center; gap: var(--space-1); }
.facts svg { flex: none; color: var(--text-3); }
.firm { display: flex; align-items: flex-start; gap: var(--space-2); margin: var(--space-3) 0; padding-top: var(--space-3); border-top: 1px solid var(--divider); font-size: var(--font-size-aux); line-height: 20px; color: var(--text-2); }
.firm svg { flex: none; margin-top: 2px; color: var(--text-3); }
.lock { display: flex; align-items: center; gap: 2px; color: var(--text-3); }
.second { border-color: var(--primary-line); color: var(--primary-text); }
.fine { font-size: var(--font-size-aux); line-height: 20px; color: var(--text-3); }
.none { padding: var(--space-4) 0; }
.none > svg { color: var(--warning-text); }
</style>
