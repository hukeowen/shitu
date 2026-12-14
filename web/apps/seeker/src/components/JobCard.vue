<script setup lang="ts">
import { computed } from 'vue'
import { useDict, type MatchResultCard } from '@shitu/api-client'
import { IconBuildingComplex, IconMapPin, IconUsers } from '@shitu/ui-icons'
import MatchWhy from '@/components/MatchWhy.vue'
import { factChips, perkTags } from '@/utils/facts'
import { fmtSalary } from '@/utils/format'

/**
 * S-16 匹配结果岗位卡（D-65）：三档匹配度（不显示数字）、到手工资、发薪方式（日结 / 周结醒目）、
 * 岗位事实标签（只陈述事实）、地点、剩余名额、为什么推荐、风险提示。
 * viewOnly：已有进行中的报名 / 已在岗时只能查看岗位，不出现「报名」字样。
 * hideNotes：结果页顶部已经统一展示过的默认做法说明，卡片里不再重复。
 */
const props = defineProps<{ job: MatchResultCard; top?: boolean; viewOnly?: boolean; hideNotes?: string[] }>()
const emit = defineEmits<{ open: [jobId: string] }>()
const { label } = useDict()

const perks = computed(() => perkTags(props.job.facts, label))
const chips = computed(() => factChips(props.job.facts, label))
const notes = computed(() => (props.job.defaultNotes ?? []).filter((n) => !(props.hideNotes ?? []).includes(n)))
</script>

<template>
  <article class="acard jc" role="button" tabindex="0" data-testid="job-card" @click="emit('open', job.jobId)" @keydown.enter="emit('open', job.jobId)">
    <div class="jc-hd">
      <h3>{{ job.title }}</h3>
      <span v-if="job.matchLevel" class="status-tag" :class="{ 'status-tag--info': job.matchLevel === 'HIGH' }" data-testid="match-level">{{ label('MatchLevel', job.matchLevel) }}</span>
    </div>
    <!-- 每张卡都带「（综合）」：后端校验文案把岗位薪资叫「月综合薪资」（JobService） -->
    <p class="salary"><b>{{ fmtSalary(job.salaryMin, job.salaryMax) }}</b><span>元/月（综合）</span></p>
    <p v-if="perks.length" class="perk"><span v-for="t in perks" :key="t" class="chip-perk" data-testid="pay-tag">{{ t }}</span></p>
    <ul v-if="chips.length" class="chips">
      <li v-for="c in chips" :key="c" class="chip">{{ c }}</li>
    </ul>
    <ul class="facts">
      <li v-if="job.city"><IconMapPin :size="18" />{{ job.city }}<template v-if="job.district && job.district !== job.city"> {{ job.district }}</template></li>
      <li :class="{ low: job.quotaRemaining <= 5 }"><IconUsers :size="18" />剩余 {{ job.quotaRemaining }} 个名额</li>
    </ul>
    <MatchWhy :reason="job.reason" :risks="job.risks" :notes="notes" />
    <p class="firm">
      <IconBuildingComplex :size="16" />
      <span>{{ job.address || job.city }}<template v-if="job.companyName"> · {{ job.companyName }}</template></span>
    </p>
    <!-- 整张卡已是可聚焦的按钮，里面这颗不再单独占一个键盘焦点 -->
    <van-button block tabindex="-1" :type="top && !viewOnly ? 'primary' : 'default'" :class="{ second: !top || viewOnly }" @click.stop="emit('open', job.jobId)">{{ viewOnly ? '查看岗位' : '查看并报名' }}</van-button>
  </article>
</template>

<style scoped>
.jc { cursor: pointer; }
.jc:focus-visible { outline: 2px solid var(--primary); outline-offset: 2px; }
.jc-hd { display: flex; align-items: flex-start; justify-content: space-between; gap: var(--space-3); }
.jc-hd h3 { min-width: 0; font-size: var(--font-size-title); font-weight: var(--font-weight-semibold); line-height: 26px; color: var(--text-1); }
.jc-hd .status-tag { flex: none; margin-top: 2px; }
.facts { display: flex; flex-wrap: wrap; gap: var(--space-1) var(--space-5); margin-top: var(--space-3); font-size: var(--font-size-body); color: var(--text-1); }
.facts li { display: flex; align-items: center; gap: var(--space-1); }
.facts svg { flex: none; color: var(--text-3); }
.facts .low, .facts .low svg { color: var(--warning-text); }
.firm { display: flex; align-items: flex-start; gap: var(--space-2); margin: var(--space-3) 0; padding-top: var(--space-3); border-top: 1px solid var(--divider); font-size: var(--font-size-aux); line-height: 20px; color: var(--text-2); }
.firm svg { flex: none; margin-top: 2px; color: var(--text-3); }
.firm span { min-width: 0; }
.second { border-color: var(--primary-line); color: var(--primary-text); }
</style>
