<script setup lang="ts">
import { IconCircleExclamationPoint } from '@shitu/ui-icons'

/**
 * 推荐说明（D-65，结果页 / 预览页 / 岗位详情公用）：「为什么推荐」一段话 + 逐条风险提示 + 这条结果涉及的默认做法。
 * 文字都是后端生成的，原样展示；风险提示用提示色，不用红色。
 */
defineProps<{ reason?: string | null; risks?: string[] | null; notes?: string[] | null }>()
</script>

<template>
  <div v-if="reason" class="why-box" data-testid="match-reason">
    <b>为什么推荐</b>
    <p>{{ reason }}</p>
  </div>
  <div v-if="risks?.length" class="risk-box" data-testid="match-risks">
    <b><IconCircleExclamationPoint :size="14" :stroke-width="2" />风险提示</b>
    <ul>
      <li v-for="r in risks" :key="r">{{ r }}</li>
    </ul>
  </div>
  <p v-for="n in notes ?? []" :key="n" class="why-note">{{ n }}</p>
</template>

<style scoped>
.why-box, .risk-box { margin-top: var(--space-3); padding: var(--space-2) var(--space-3); border-radius: var(--radius-control); font-size: var(--font-size-body); line-height: 22px; color: var(--text-1); }
.why-box { background: var(--primary-bg); }
.risk-box { margin-top: var(--space-2); background: var(--warning-soft); }
.why-box b, .risk-box b { display: flex; align-items: center; gap: var(--space-1); font-size: var(--font-size-aux); font-weight: var(--font-weight-semibold); line-height: 20px; }
.why-box b { color: var(--primary-text); }
.risk-box b { color: var(--warning-text); }
.risk-box li { position: relative; padding-left: var(--space-3); }
.risk-box li::before { content: ''; position: absolute; left: 2px; top: 9px; width: 4px; height: 4px; border-radius: 50%; background: var(--warning-text); }
.risk-box li + li { margin-top: 2px; }
.why-note { margin-top: var(--space-2); font-size: var(--font-size-aux); line-height: 20px; color: var(--text-3); }
</style>
