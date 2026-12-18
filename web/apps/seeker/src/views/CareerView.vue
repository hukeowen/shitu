<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'
import { useRouter } from 'vue-router'
import { showConfirmDialog, showSuccessToast, showToast } from 'vant'
import { errorMessage, seekerApi } from '@shitu/api-client'
import AppBar from '@/components/AppBar.vue'
import { useAuthStore } from '@/stores/auth'
import { buildPlan, followUp, type CareerPlan } from '@/utils/career'

/**
 * 职业规划师建议（D-78）：匹配结果页的第二个出口。不出选择题，像聊天一样让用户自己说：
 * 现在做什么 → 有什么证书和经验 → 往后 3 年、5 年、10 年想做成什么样，然后倒推出一份建议
 * （往后怎么走、要练的本事、要拿的证、怎么学、面试怎么说）。聊的内容只存在本机这次会话里；
 * 点「让规划师联系我」才会把这三段话交给平台（走问题反馈，回复在消息中心）。
 */
const router = useRouter()
const auth = useAuthStore()

interface Msg { who: 'bot' | 'me'; lines: string[]; plan?: CareerPlan }
const ASKS = [
  ['你好，我是蓝职通的职业规划师。', '不用选题，像聊天一样跟我说就行。', '先说说：你现在做什么工作？做了多久？'],
  ['有没有证书、手艺或者经验？', '比如叉车证、电工证、焊工证、驾照，或者带过班组。没有就直接说「没有」。'],
  ['往后 3 年、5 年、10 年，你想做成什么样？', '比如当技术工、当班组长、学一门手艺自己干。想到哪说到哪。'],
]
const KEY = 'shitu.career'
function restore(): { msgs: Msg[]; said: string[] } {
  try {
    const v = JSON.parse(sessionStorage.getItem(KEY) ?? 'null')
    if (v && Array.isArray(v.msgs) && Array.isArray(v.said)) return v
  } catch {
    /* ignore */
  }
  return { msgs: [{ who: 'bot', lines: ASKS[0]! }], said: [] }
}
const state = restore()
const msgs = ref<Msg[]>(state.msgs)
/** 用户依次说的三段话：现状、证书经验、目标 */
const said = ref<string[]>(state.said)
const plan = computed(() => [...msgs.value].reverse().find((m) => m.plan)?.plan ?? null)
const text = ref('')
const MAX = 200
const sent = ref(false)
const sending = ref(false)

function save() {
  try {
    sessionStorage.setItem(KEY, JSON.stringify({ msgs: msgs.value, said: said.value }))
  } catch {
    /* ignore */
  }
}
async function toEnd() {
  await nextTick()
  window.scrollTo({ top: document.documentElement.scrollHeight, behavior: 'smooth' })
}

const placeholder = computed(() => (plan.value ? '还想问什么，直接说' : ['比如：在电子厂做普工，两年了', '比如：有叉车证 / 没有', '比如：想学电工，以后当师傅'][said.value.length] ?? '直接说'))

function send() {
  const t = text.value.trim()
  if (!t) return showToast('先说两句再发')
  text.value = ''
  msgs.value.push({ who: 'me', lines: [t] })
  if (plan.value) {
    msgs.value.push({ who: 'bot', lines: followUp(plan.value, t) })
  } else {
    said.value.push(t)
    if (said.value.length < 3) {
      msgs.value.push({ who: 'bot', lines: ASKS[said.value.length]! })
    } else {
      const p = buildPlan(said.value[0]!, said.value[1]!, said.value[2]!)
      msgs.value.push({ who: 'bot', lines: [p.summary], plan: p })
      msgs.value.push({ who: 'bot', lines: ['还想知道什么可以接着问我，比如要考什么证、怎么开始学、面试怎么说。'] })
    }
  }
  save()
  void toEnd()
}

async function restart() {
  try {
    await showConfirmDialog({ title: '重新聊一次', message: '刚才聊的内容会清掉，确定吗？', confirmButtonText: '重新聊', cancelButtonText: '不了' })
  } catch {
    return
  }
  msgs.value = [{ who: 'bot', lines: ASKS[0]! }]
  said.value = []
  sent.value = false
  save()
  window.scrollTo(0, 0)
}

/** 让真人规划师联系：把说的三段话交给平台。没登录先登录，回来接着聊 */
async function callMe() {
  if (!plan.value || sending.value) return
  if (!auth.isLoggedIn) {
    try {
      await showConfirmDialog({ title: '先登录', message: '登录后规划师才知道怎么联系你。聊的内容会留着。', confirmButtonText: '去登录', cancelButtonText: '先不用' })
    } catch {
      return
    }
    void router.push({ path: '/login', query: { redirect: '/career' } })
    return
  }
  try {
    await showConfirmDialog({ title: '让规划师联系我', message: '会把你刚才说的现状、证书和想法交给平台的规划师，用你登录的手机号联系你。', confirmButtonText: '好的', cancelButtonText: '先不用' })
  } catch {
    return
  }
  sending.value = true
  try {
    const content = `【职业规划咨询】方向：${plan.value.track.name}\n现在：${said.value[0]}\n证书经验：${said.value[1]}\n想法：${said.value[2]}`.slice(0, 500)
    await seekerApi.submitFeedback({ category: 'OTHER', content })
    sent.value = true
    showSuccessToast('已交给规划师')
    msgs.value.push({ who: 'bot', lines: ['已经交给规划师了，会用你登录的手机号联系你，回复也会出现在底部的「消息」里。'] })
    save()
    void toEnd()
  } catch (e) {
    showToast(errorMessage(e, '没交上去，请稍后再试'))
  } finally {
    sending.value = false
  }
}
</script>

<template>
  <div class="career">
    <AppBar title="职业规划师建议" fallback="/">
      <template #right><button v-if="said.length" type="button" class="bar-act" @click="restart">重新聊</button></template>
    </AppBar>

    <div class="pad chat" data-testid="career-chat">
      <div v-for="(m, i) in msgs" :key="i" class="msg" :class="m.who">
        <div class="bubble">
          <p v-for="(l, k) in m.lines" :key="k">{{ l }}</p>
          <div v-if="m.plan" class="plan" data-testid="career-plan">
            <section v-for="s in m.plan.sections" :key="s.title">
              <h3>{{ s.title }}</h3>
              <ul><li v-for="it in s.items" :key="it">{{ it }}</li></ul>
            </section>
            <p class="fine">这是按你说的情况给的参考建议，具体以当地考点和用人单位的要求为准。</p>
          </div>
        </div>
      </div>

      <div v-if="plan" class="acts">
        <van-button type="primary" size="large" block data-testid="career-call" :loading="sending" :disabled="sent" @click="callMe">{{ sent ? '已交给规划师' : '让规划师联系我' }}</van-button>
        <van-button size="large" block @click="router.replace(auth.isLoggedIn ? '/match/result' : '/match/preview')">回去看匹配结果</van-button>
      </div>
      <div class="input-gap"></div>
    </div>

    <form class="bottom-bar row say" @submit.prevent="send">
      <van-field
        v-model="text"
        class="say-in"
        type="textarea"
        rows="1"
        autosize
        :maxlength="MAX"
        :placeholder="placeholder"
        :border="false"
        data-testid="career-input"
      />
      <van-button type="primary" native-type="submit" class="say-go" data-testid="career-send">发送</van-button>
    </form>
  </div>
</template>

<style scoped>
.career { min-height: 100vh; }
.chat { display: grid; gap: var(--space-3); }
.msg { display: flex; }
.msg.me { justify-content: flex-end; }
.bubble { max-width: 88%; padding: var(--space-3) var(--space-4); border-radius: var(--radius-card); background: var(--bg-card); font-size: var(--font-size-section); line-height: 26px; color: var(--text-1); }
.msg.me .bubble { background: var(--primary); color: var(--text-on-primary); }
.bubble p + p { margin-top: var(--space-1); }
.plan { margin-top: var(--space-3); padding-top: var(--space-3); border-top: 1px solid var(--divider); }
.plan section + section { margin-top: var(--space-4); }
.plan h3 { font-size: var(--font-size-section); font-weight: var(--font-weight-semibold); color: var(--text-1); }
.plan ul { margin-top: var(--space-1); }
.plan li { position: relative; padding-left: var(--space-4); font-size: var(--font-size-body); line-height: 24px; color: var(--text-2); }
.plan li::before { content: ''; position: absolute; left: 4px; top: 10px; width: 5px; height: 5px; border-radius: 50%; background: var(--primary); }
.fine { margin-top: var(--space-3); font-size: var(--font-size-aux); line-height: 20px; color: var(--text-3); }
.acts { display: grid; gap: var(--space-3); margin-top: var(--space-2); }
.input-gap { height: calc(96px + env(safe-area-inset-bottom)); }
.say { align-items: flex-end; gap: var(--space-2); }
.say-in { flex: 1; min-height: 48px; padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-control); font-size: var(--font-size-section); }
.say-go { flex: none; min-width: 72px; height: 48px; }
</style>
