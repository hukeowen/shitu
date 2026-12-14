// 逐页冒烟：三个企业端 / 平台端把不带参数的页面挨个直接输地址打开（等于刷新、收藏夹、别人发来的链接），
// 每一页都不能：脚本报错、接口 5xx、白屏、掉到「页面不存在」。带查询参数的入口另外挑常用的几个打开。
// 只看、不点、不写数据。由 e2e.mjs 自动加载。
export default (h) => {
  async function tour(prefix, pages) {
    const ui = h.ui
    const bad = []
    for (const p of pages) {
      const before = { problems: ui.problems.length, api: ui.apiErrors.length }
      await ui.goto(prefix + p)
      await ui.sleep(1800)
      const text = String(await ui.ev('document.body.innerText') ?? '')
      const url = await ui.url()
      const errs = ui.problems.slice(before.problems).filter((x) => x.startsWith('脚本报错'))
      const api = ui.apiErrors.slice(before.api).filter((x) => / → 5\d\d /.test(x))
      if (errs.length) bad.push(`${p}：${errs[0]}`)
      if (api.length) bad.push(`${p}：接口 ${api[0]}`)
      if (text.replace(/\s/g, '').length < 20) bad.push(`${p}：白屏`)
      if (text.includes('页面不存在')) bad.push(`${p}：页面不存在`)
      if (url.includes('/login')) bad.push(`${p}：被踢回登录页`)
    }
    if (bad.length) throw new Error(`${bad.length} 个页面有问题：\n      ` + bad.join('\n      '))
    ui.log(`   · ${pages.length} 个页面逐个打开，没有报错`)
  }

  return {
    async smokeConsole() {
      await h.loginConsole('13800000001')
      await tour('/admin', [
        '/owner/overview', '/owner/bills', '/owner/channel-report',
        '/pm/board', '/pm/jobs', '/pm/jobs/edit', '/pm/staff', '/pm/duty', '/pm/duty?tab=pay', '/pm/advance', '/pm/incidents', '/pm/resign', '/pm/roster', '/pm/kb',
        '/payroll/batches', '/payroll/recon', '/payroll/appeals',
        '/site/home', '/site/todo', '/site/todo?tab=cancel', '/site/onboard', '/site/follow', '/cancel-requests',
        '/broker/pool', '/broker/rematch', '/broker/report',
        '/circulation/people', '/circulation/ledger',
        '/settings/org', '/settings/projects', '/settings/channels',
      ])
    },

    async smokeOps() {
      await h.loginOps()
      await tour('/ops', [
        '/ops/overview', '/ops/attribution',
        '/companies/list', '/companies/stock',
        '/governance/job-audit', '/governance/complaints', '/governance/compliance', '/governance/credit', '/governance/feedback', '/governance/throttle',
        '/engine/quiz', '/engine/params', '/engine/match-snapshot', '/engine/match-snapshot?sessionId=MS_NOT_EXIST',
        '/settlement/rules', '/settlement/bills', '/settlement/audit',
        '/system/admins', '/system/holidays', '/system/params', '/system/templates',
      ])
    },

    async smokeStaff() {
      await h.loginStaff('13800000003')
      await tour('/staff', [
        '/', '/todo', '/todo/interview', '/todo/arrived', '/todo/onboard', '/todo/confirm', '/cancel-requests',
        '/employees', '/daily-pay', '/advance', '/incidents', '/reminders', '/private-pending',
        '/messages', '/notice', '/my-code', '/me',
      ])
    },
  }
}
