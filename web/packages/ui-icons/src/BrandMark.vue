<script setup lang="ts">
/**
 * 蓝职通品牌标：四个端共用的唯一一份，取自品牌方提供的标志图（assets/brand-mark.png，外围已抠成透明）。
 * 旁边总有「蓝职通」文字，所以标本身是装饰性的。换标志时同步替换 ../public/favicon.png。
 */
import markUrl from './assets/brand-mark.png'

withDefaults(defineProps<{ size?: number }>(), { size: 24 })
</script>

<template>
  <img :src="markUrl" :width="size" :height="size" alt="" aria-hidden="true" class="brand-mark" />
</template>

<style scoped>
.brand-mark { display: block; flex: none; object-fit: contain; }
</style>
