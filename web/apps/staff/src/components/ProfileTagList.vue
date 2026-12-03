<script setup lang="ts">
import { computed } from 'vue'

/**
 * 求职者答题情况（D-65 画像摘要）：后端给的是一句一句的标签（「做过：普工 / 流水线」「通勤：60 分钟内」…），原样展示，
 * 「：」前面当小标题。最低工资要求只说「已填 / 不确定」，驻场看不到金额；驻场只能看，不能改。
 */
const props = defineProps<{ tags: string[] }>()
const rows = computed(() =>
  props.tags.map((t) => {
    const i = t.indexOf('：')
    return i > 0 && i <= 8 ? { k: t.slice(0, i), v: t.slice(i + 1) } : { k: '', v: t }
  }),
)
</script>

<template>
  <dl class="ptags">
    <div v-for="(r, i) in rows" :key="i" :class="{ plain: !r.k }">
      <dt v-if="r.k">{{ r.k }}</dt>
      <dd>{{ r.v }}</dd>
    </div>
  </dl>
  <p class="ptags-note">最低工资要求只给系统配岗位用，这里不显示金额。</p>
</template>

<style scoped>
.ptags { margin: 0; display: grid; gap: 6px; font-size: var(--font-size-body); line-height: 1.5; }
.ptags > div { display: grid; grid-template-columns: 6em minmax(0, 1fr); gap: var(--space-2); }
.ptags > div.plain { grid-template-columns: minmax(0, 1fr); }
.ptags dt { color: var(--text-3); }
.ptags dd { margin: 0; color: var(--text-1); overflow-wrap: anywhere; }
.ptags-note { margin: var(--space-2) 0 0; font-size: var(--font-size-min); line-height: 1.5; color: var(--text-3); }
</style>
