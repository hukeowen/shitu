<script setup lang="ts">
import { BrandMark } from '@shitu/ui-icons'

/** S-01 启动页（D-78 / D-79）：全屏只有商标、「蓝职通」和下面一行小字；约 2 秒自动进入，点一下也能直接进。 */
const emit = defineEmits<{ enter: [] }>()
</script>

<template>
  <button type="button" class="splash" data-testid="splash" aria-label="进入蓝职通" @click="emit('enter')">
    <BrandMark :size="88" />
    <span class="name">蓝职通</span>
    <span class="slogan">蓝职通，不止于找工作，职有前程</span>
  </button>
</template>

<style scoped>
.splash { position: fixed; inset: 0; z-index: 3000; display: flex; flex-direction: column; align-items: center; justify-content: center; width: 100%; padding: 0 var(--space-page) 12vh; border: 0; background: var(--bg-card); }
/* 品牌字标：全站只有启动屏用这个字号 */
.name { margin-top: var(--space-5); font-size: 32px; font-weight: var(--font-weight-semibold); line-height: 40px; letter-spacing: 4px; text-indent: 4px; color: var(--text-1); }
.slogan { margin-top: var(--space-3); font-size: var(--font-size-body); line-height: 22px; color: var(--text-2); }
</style>
