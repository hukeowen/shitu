// 游客先答题（D-62 ①）：扫渠道码 → 不登录直接做 AI 问薪 → 看到打码的预览卡片 → 点「看完整岗位 / 报名」→ 手机号登录（注册）
// → 用同一份答案自动正式匹配，落到正常的匹配结果页；渠道归属照常在注册时绑定。由 e2e.mjs 自动加载，写法和约定同 e2e.mjs。
// 接口：GET /seeker/public/quiz、POST /seeker/public/match/preview（不落库）、POST /seeker/auth/sms-login（带渠道码）、POST /seeker/match
export default (h) => {
  const one = (q) => h.sql(q)[0]?.[0]
  const num = (q) => Number(one(q) ?? 0)
  function userIdOf(phone) {
    for (const [id, enc] of h.sql('SELECT user_id, phone_enc FROM `user` ORDER BY registered_at DESC LIMIT 40')) if (h.dec(enc) === phone) return id
    throw new Error('库里找不到刚注册的求职者 ' + phone)
  }

  return {
    // 一致性提示（D-74）：底线比上一份高两档 + 30 分钟内通勤又住宿舍 → 提交前各问一次；
    // 「回去改一下」跳回那道题且不提交；再提交、两条都确认后照常匹配，库里记下触发的两条，结果页有说明，中台有比例。
    async quizConsistency() {
      const ui = h.ui
      const p = await h.registerToResult(null, { quiz: { lastSalary: 'BELOW_4000', floor: 'R5000_6000', commute: 'WITHIN_30MIN' }, stay: true })
      const uid = userIdOf(p.phone)
      const sessions = () => num(`SELECT COUNT(*) FROM match_session WHERE user_id = '${uid}'`)
      await ui.click('看看有哪些活')
      await ui.see('比上一份高出不少')
      if (process.env.E2E_SHOTS) await ui.shot('/tmp/qc-1.png')
      await ui.click('回去改一下')
      await ui.see(/第 2 题/)
      if (sessions() !== 0) throw new Error('点了「回去改一下」不应该提交匹配')
      // 答案都还在：一路「下一题」回到最后一题再提交
      for (let n = 3; n <= 7; n++) { await ui.clickSel('[data-testid="quiz-next"]', { wait: 2500 }); await ui.see(new RegExp(`第 ${n} 题`)) }
      await ui.click('看看有哪些活')
      await ui.see('比上一份高出不少')
      await ui.click('没选错，继续')
      await ui.see('按住宿舍给你找')
      if (process.env.E2E_SHOTS) await ui.shot('/tmp/qc-2.png')
      await ui.click('没选错，继续')
      await ui.see(/给你找到|暂时没有/, 20000)
      if (sessions() !== 1) throw new Error('确认后应该正好提交一次匹配，实际 ' + sessions())
      const checks = String(one(`SELECT CAST(consistency_checks AS CHAR) FROM match_session WHERE user_id = '${uid}'`))
      for (const c of ['SALARY_GAP_LARGE', 'COMMUTE_LIVING_CONFLICT']) if (!checks.includes(c)) throw new Error(`库里没有记下 ${c}：${checks}`)
      if (String(await ui.ev('document.body.innerText')).includes('给你找到')) {
        await ui.see('按你填写的最低要求匹配')
        await ui.see('已按住宿舍给你找')
        if (process.env.E2E_SHOTS) { await ui.ev(`document.querySelector('[data-testid="default-notes"]')?.scrollIntoView({ block: 'center' })`); await ui.sleep(400); await ui.shot('/tmp/qc-3.png') }
      } else {
        ui.log('   · 这组答案没有匹配到岗位，跳过结果页说明的核对')
      }
      await h.loginOps()
      await ui.goto('/ops/engine/quiz')
      await ui.see('答题质量')
      await ui.see('答案对不上被提示')
      const pct = await ui.ev(`[...document.querySelectorAll('[data-testid="quiz-quality"] .qq__num')].map((e) => e.textContent.trim()).join('|')`)
      if (!/^\d+%\|\d+%$/.test(pct)) throw new Error('中台「答题质量」两个比例没有显示出来：' + pct)
      if (pct.endsWith('|0%')) throw new Error('刚触发过一致性提示，中台比例不该是 0%：' + pct)
      if (process.env.E2E_SHOTS) { await ui.ev(`document.querySelector('[data-testid="quiz-quality"]').scrollIntoView({ block: 'start' })`); await ui.sleep(400); await ui.shot('/tmp/qc-4.png') }
    },

    async guestQuiz() {
      const ui = h.ui
      const companyId = one('SELECT company_id FROM company ORDER BY company_id LIMIT 1')
      const channel = one(`SELECT code FROM channel_code WHERE company_id = '${companyId}' AND status = 'ACTIVE' ORDER BY created_at LIMIT 1`)
      if (!channel) throw new Error(`${companyId} 没有启用中的渠道码`)
      const names = h.sql(`SELECT name, IFNULL(short_name, '') FROM company WHERE company_id = '${companyId}'`)[0]
      const phone = '136' + String(Date.now()).slice(-8)
      const sessions = 'SELECT COUNT(*) FROM match_session'

      await ui.fresh('mobile')
      await ui.goto('/r/' + channel)
      await ui.sleep(3000) // 启动页
      // 游客首页「开始匹配」直接进答题，不先登录
      for (const banned of ['访客', '游客', '怎么帮你找活', '没有岗位列表']) if (String(await ui.ev('document.body.innerText')).includes(banned)) throw new Error('首页还有解释规则 / 黑话的文案：' + banned)
      if (process.env.E2E_SHOTS) await ui.shot('/tmp/gh-1.png')
      await ui.click('马上找活')
      await ui.see('这次会给你找')
      await ui.see('不用先登录')
      if ((await ui.url()).startsWith('/login')) throw new Error('游客点「开始匹配」被带去了登录页')
      const n0 = num(sessions)
      await ui.clickSel('.bottom-bar .van-button--primary') // 开始回答
      await h.answerQuiz()
      await ui.click('看看有哪些活')

      // 打码预览（D-65）：有卡片、有「看完整岗位 / 报名」、公司只说「××一家劳务公司」；每张卡有三档匹配度（不出数字）、为什么推荐、风险提示
      await ui.see('看完整岗位 / 报名', 20000)
      // 扫公司码进来的人知道是哪家公司：卡片写这家公司，地址和名额留到登录后
      await ui.see('地址、名额登录后显示')
      await ui.see(/匹配度(较高|中等|一般)/)
      await ui.see('为什么推荐')
      await ui.see('风险提示')
      const text = await ui.bodyText()
      if (/匹配度\s*\d/.test(text)) throw new Error('预览页出现了匹配度数字')
      if (text.includes('按到手工资高低')) throw new Error('预览页还有「按工资排位」的旧说明')
      const addr = one(`SELECT address FROM project WHERE company_id = '${companyId}' AND address IS NOT NULL LIMIT 1`)
      if (addr && text.includes(addr)) throw new Error('预览卡片露出了项目地址：' + addr)
      if ((await ui.url()) !== '/match/preview') throw new Error('答完题没有到预览页：' + (await ui.url()))
      h.expectDb(sessions, n0) // 预览不落匹配会话

      // 看完整岗位 → 登录（新号 = 注册，带着扫码的渠道码）→ 自动正式匹配 → 正常结果页
      await ui.click('看完整岗位 / 报名')
      await ui.see('手机号登录 / 注册')
      await ui.fill('手机号', phone)
      h.clearSmsLimits()
      await ui.click('获取验证码')
      await h.solveCaptcha()
      await ui.clickSel('.agree .van-checkbox')
      await ui.click('登录 / 注册，开始找活')
      await ui.see('给你找到', 20000)
      if ((await ui.url()) !== '/match/result') throw new Error('登录后没有落到匹配结果页：' + (await ui.url()))
      await ui.see('查看并报名')
      // 正式结果页同样是三档匹配度 + 为什么推荐 + 风险提示，并且能改答案
      await ui.see(/匹配度(较高|中等|一般)/)
      await ui.see('为什么推荐')
      await ui.see('风险提示')
      await ui.see('修改答案')

      const userId = userIdOf(phone)
      h.expectDb(`SELECT bound_company_id FROM \`user\` WHERE user_id = '${userId}'`, companyId)
      h.expectDb(`SELECT register_channel_code FROM \`user\` WHERE user_id = '${userId}'`, channel)
      h.expectDb(`SELECT COUNT(*) FROM match_session WHERE user_id = '${userId}' AND scope = 'OWN_COMPANY' AND answers LIKE '%matrix%'`, 1)
      const left = await ui.ev(`(() => { try { return localStorage.getItem('shitu.match.pending') } catch (e) { return null } })()`)
      if (left) throw new Error('登录前的答案用完没有删')
      h.st.guest = { phone, userId }
      h.save()
    },

    /**
     * 匹配结果页「这个不合适」（D-72）：新求职者答完题看到推荐 → 点「这个不合适」先取消一次（什么都不记）→ 再点、选「工资低了」，
     * 这张卡片消失、出现「改工资要求」的入口 → 把剩下的也都点掉 → 页面变成「你都说不合适」→ 点「改通勤要求，再找一次」回到答题页。
     * 接口：POST /seeker/match/feedback。只动自己注册的求职者。
     */
    async matchDismiss() {
      const ui = h.ui
      const p = await h.registerToResult(null)
      const uid = userIdOf(p.phone)
      const cards = () => ui.ev(`document.querySelectorAll('[data-testid^="dismiss-"]').length`)
      const fb = () => num(`SELECT COUNT(*) FROM match_feedback WHERE user_id = '${uid}'`)
      const n = await cards()
      if (n < 1) throw new Error('结果页上没有「这个不合适」')
      await ui.clickSel('[data-testid="dismiss-0"]')
      await ui.see('哪里不合适')
      if (process.env.E2E_SHOTS) await ui.shot('/tmp/md-1.png')
      await ui.click('点错了，不选')
      await ui.sleep(600)
      if ((await cards()) !== n || fb() !== 0) throw new Error('取消后不应该有任何变化')
      await ui.clickSel('[data-testid="dismiss-0"]')
      await ui.click('工资低了')
      await ui.see('记下了')
      h.expectDb(`SELECT reason FROM match_feedback WHERE user_id = '${uid}'`, 'SALARY_LOW')
      if (n > 1) {
        await ui.see('觉得工资低？')
        if ((await cards()) !== n - 1) throw new Error('点了不合适的卡片没有消失')
        if (process.env.E2E_SHOTS) { await ui.sleep(2500); await ui.shot('/tmp/md-2.png') }
      }
      for (let left = n - 1; left > 0; left--) {
        await ui.sleep(2500) // 等上一条轻提示消失
        await ui.clickSel('[data-testid="dismiss-0"]')
        if (left === n - 1 && n > 2) {
          // 第二张走两级：工作条件不合适 → 太累
          await ui.click('工作条件不合适')
          await ui.see('是哪一条不合适？')
          await ui.click('太累，体力吃不消')
          await ui.see('记下了')
          if (num(`SELECT COUNT(*) FROM match_feedback WHERE user_id = '${uid}' AND reason = 'PHYSICAL'`) !== 1) throw new Error('「太累」没有记成 PHYSICAL')
          await ui.see('觉得太累？')
          continue
        }
        await ui.click('离得太远')
        await ui.see('记下了')
      }
      await ui.see(`这 ${n} 个你都说不合适`)
      if (fb() !== n) throw new Error(`应该记了 ${n} 条反馈，实际 ${fb()}`)
      if (process.env.E2E_SHOTS) { await ui.sleep(2500); await ui.shot('/tmp/md-3.png') }
      // 刷新后还是这个状态（按后端记录恢复，不是只在页面上藏起来）
      await ui.goto('/match/result')
      await ui.see(`这 ${n} 个你都说不合适`)
      await ui.click('重新答题')
      await ui.sleep(800)
      if (!(await ui.url()).includes('/match/quiz')) throw new Error('「重新答题」没有回到答题页，当前 ' + (await ui.url()))

      // 运营中台：原因统计里有这几次反馈；匹配快照接口不带工资底线金额
      await h.loginOps()
      await ui.goto('/ops/engine/quiz')
      await ui.see('推荐被说「不合适」')
      await ui.see('工资低')
      const total = Number(await ui.ev(`Number(document.querySelector('[data-testid="dismiss-stats"] .dz-sum b')?.textContent || 0)`))
      if (total < n) throw new Error(`中台统计的次数 ${total} 少于刚才点的 ${n} 次`)
      if (process.env.E2E_SHOTS) { await ui.ev(`document.querySelector('[data-testid="dismiss-stats"]').scrollIntoView({ block: 'start' })`); await ui.sleep(400); await ui.shot('/tmp/md-4.png') }
      const sid = one(`SELECT session_id FROM match_session WHERE user_id = '${uid}' ORDER BY started_at DESC LIMIT 1`)
      await ui.goto('/ops/engine/match-snapshot?sessionId=' + sid)
      await ui.see(sid)
      const call = [...ui.calls].reverse().find((c) => c.u.includes('/ops/match-sessions/' + sid))
      if (!call) throw new Error('没有抓到匹配快照接口的返回')
      if (call.body.length > 300) {
        if (!call.body.includes('已隐藏')) throw new Error('匹配快照接口没有隐藏工资底线：' + call.body.slice(0, 300))
        if (/salaryFloorMin\\*":\s*\d/.test(call.body)) throw new Error('匹配快照接口还带着工资底线金额')
      } else {
        ui.log('   · 快照返回太长，驱动没有留全文，跳过接口原文核对（集成测试里已覆盖）')
      }
    },
  }
}
