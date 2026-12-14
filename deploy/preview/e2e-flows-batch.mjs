// 驻场批量操作与答题漏斗。
// 覆盖：POST /tenant/applications/batch/acknowledge（公司后台）、POST /tenant/applications/batch/arrive、/batch/pass（驻场手机端）、
//       POST /tenant/advances/batch/site-approve（驻场手机端）、
//       POST /seeker/quiz/step 与运营中台「各题进入 / 放弃人数」。
export default (h) => ({
  /**
   * 两名新求职者报名同一家公司 → 驻场在公司后台待办清单勾选两人「批量知悉」→ 驻场在手机端待面试页「批量」选两人「批量到厂确认」。
   * 自己注册求职者，不动演示数据；再到已到厂页「批量面试通过」。结束后两人停在「待确权」。
   */
  async batchOps() {
    const ui = h.ui
    const one = (q) => h.sql(q)[0]?.[0]
    const channel = one("SELECT code FROM channel_code WHERE company_id = 'C10001' AND status = 'ACTIVE' LIMIT 1")
    const apps = []
    const phones = []
    for (let i = 0; i < 2; i++) {
      const p = await h.registerAndApply(channel)
      phones.push(p.phone)
      apps.push(one("SELECT application_id FROM application WHERE status = 'PENDING_INTERVIEW' ORDER BY created_at DESC LIMIT 1"))
    }
    const inList = `('${apps.join("','")}')`

    // ---- 公司后台：待知悉页签勾选两人 → 批量知悉
    await h.loginConsole('13800000003')
    await ui.goto('/admin/site/todo')
    await ui.see(apps[1])
    const boxSel = '.el-table__body td.sel-col .el-checkbox'
    for (const id of apps) {
      const nth = await ui.ev(`[...document.querySelectorAll('.el-table__body tr')].filter((r) => r.querySelector('td.sel-col .el-checkbox')).findIndex((r) => r.innerText.includes('${id}'))`)
      if (nth < 0) throw new Error('待知悉列表里找不到可勾选的 ' + id)
      await ui.clickSel(boxSel, { nth })
    }
    await ui.see('已选 2 人')
    await ui.click('批量知悉')
    await ui.see('将为 2 人推送同一份面试信息')
    await ui.click('知悉并推送（2 人）')
    await ui.see('已为 2 人推送面试信息')
    h.expectDb(`SELECT COUNT(*) FROM application WHERE application_id IN ${inList} AND acknowledged_at IS NOT NULL AND interview_at IS NOT NULL`, 2)

    // ---- 驻场手机端：待面试页 → 批量 → 选两人 → 批量到厂确认
    await h.loginStaff('13800000003')
    await ui.goto('/staff/todo')
    await ui.click('待面试')
    await ui.sleep(800)
    await ui.clickSel('button.batch-toggle')
    for (const ph of phones) {
      const tel = h.spaced(ph)
      const nth = await ui.ev(`[...document.querySelectorAll('article.app')].findIndex((c) => c.innerText.includes('${tel}') || c.innerText.includes('${ph}'))`)
      if (nth < 0) throw new Error('待面试列表里找不到 ' + ph)
      await ui.clickSel('article.app .card-check', { nth })
    }
    await ui.see('已选 2 人')
    await ui.click('批量到厂确认')
    await ui.see('请核验本人到场、人证一致')
    await ui.click('确认到厂')
    await ui.see('已确认 2 人到厂')
    h.expectDb(`SELECT COUNT(*) FROM application WHERE application_id IN ${inList} AND arrived_at IS NOT NULL`, 2)

    // ---- 已到厂页 → 批量 → 选两人 → 批量面试通过（没通过的要写原因，只能单个标）
    await ui.goto('/staff/todo?tab=arrived')
    await ui.sleep(800)
    await ui.clickSel('button.batch-toggle')
    await ui.see('批量只能标「面试通过」')
    for (const ph of phones) {
      const tel = h.spaced(ph)
      const nth = await ui.ev(`[...document.querySelectorAll('article.app')].findIndex((c) => c.innerText.includes('${tel}') || c.innerText.includes('${ph}'))`)
      if (nth < 0) throw new Error('已到厂列表里找不到 ' + ph)
      await ui.clickSel('article.app .card-check', { nth })
    }
    await ui.see('已选 2 人')
    if (process.env.E2E_SHOTS) await ui.shot('/tmp/bp-1.png')
    await ui.click('批量面试通过')
    await ui.see('没通过的人不要选在里面')
    await ui.click('确认通过')
    await ui.see('已标记 2 人面试通过')
    h.expectDb(`SELECT COUNT(*) FROM application WHERE application_id IN ${inList} AND status = 'PENDING_CONFIRM'`, 2)
  },

  /**
   * 预支批量初审通过（D-71）：给演示公司两名在岗、没有任何异常的员工各造一笔待初审的预支，另给一名本月有旷工的员工造一笔；
   * 驻场手机端「预支初审」顶部出现「一次通过这 2 笔」，通过后两笔进待终审，有旷工提醒的那笔原样留着。跑完删掉自己造的数据。
   */
  async advBulk() {
    const ui = h.ui
    const tag = 'YZTE2E' + String(Date.now()).slice(-6)
    const SITE = '13800000003'
    const site = h.sql("SELECT member_id, phone_enc FROM member WHERE company_id = 'C10001' AND roles LIKE '%SITE%' AND status = 'NORMAL'").find((r) => h.dec(r[1]) === SITE)
    if (!site) throw new Error('演示公司里找不到驻场 ' + SITE)
    const emps = h.sql(`SELECT e.employment_id, e.user_id, e.project_id FROM employment e
      JOIN member_project m ON m.project_id = e.project_id AND m.member_id = '${site[0]}'
      JOIN user u ON u.user_id = e.user_id AND u.advance_debt = 0
      WHERE e.company_id = 'C10001' AND e.end_date IS NULL AND e.start_date < CURDATE() - INTERVAL 20 DAY
        AND NOT EXISTS (SELECT 1 FROM duty_absence a WHERE a.employment_id = e.employment_id AND a.absence_date >= CURDATE() - INTERVAL 40 DAY)
        AND NOT EXISTS (SELECT 1 FROM resign_request r WHERE r.employment_id = e.employment_id AND r.status IN ('PENDING', 'SCHEDULED', 'APPROVED'))
        AND NOT EXISTS (SELECT 1 FROM advance_request x WHERE x.user_id = e.user_id AND x.status NOT IN ('REPAID', 'REJECTED'))
      LIMIT 3`)
    if (emps.length < 3) throw new Error('演示公司里找不到 3 名没有异常的在岗员工，先跑 seed-demo.mjs refresh')
    const ids = emps.map((_, i) => tag + i)
    const inList = `('${ids.join("','")}')`
    const clean = () => {
      h.sql(`DELETE FROM advance_approval WHERE advance_id IN ${inList}`)
      h.sql(`DELETE FROM advance_request WHERE advance_id IN ${inList}`)
      h.sql(`DELETE FROM duty_absence WHERE remark = '${tag}'`)
    }
    try {
      emps.forEach(([emp, uid, proj], i) => h.sql(`INSERT INTO advance_request (advance_id, user_id, company_id, project_id, employment_id, amount, biz_month, status)
        VALUES ('${ids[i]}', '${uid}', 'C10001', '${proj}', '${emp}', 500, DATE_FORMAT(CURDATE(), '%Y-%m'), 'SUBMITTED')`))
      h.sql(`INSERT INTO duty_absence (company_id, employment_id, absence_date, absence_type, marked_by, remark) VALUES ('C10001', '${emps[2][0]}', CURDATE(), 'ABSENT', 'E2E', '${tag}')`)
      await h.loginStaff(SITE)
      await ui.goto('/staff/advance')
      await ui.see('没有异常提醒')
      const n = Number(await ui.ev(`Number(document.querySelector('[data-testid="adv-bulk"] b')?.textContent || 0)`))
      if (n < 2) throw new Error('「一次通过」里应至少有自己造的 2 笔，实际 ' + n)
      if (process.env.E2E_SHOTS) await ui.shot('/tmp/ab-1.png')
      await ui.clickSel('[data-testid="adv-bulk-go"]')
      await ui.see('请确认这些人现在都在岗')
      if (process.env.E2E_SHOTS) await ui.shot('/tmp/ab-2.png')
      await ui.click(`通过这 ${n} 笔`)
      await ui.see(`已初审通过 ${n} 笔`)
      h.expectDb(`SELECT GROUP_CONCAT(status ORDER BY advance_id) FROM advance_request WHERE advance_id IN ${inList}`, 'SITE_APPROVED,SITE_APPROVED,SUBMITTED')
    } finally {
      clean()
    }
  },

  /** 答题漏斗：一名新求职者答题，运营中台「各题进入 / 放弃人数」里第 1 题的进入人数随之增加。 */
  async quizSteps() {
    const ui = h.ui
    const entered = () => Number(h.sql('SELECT COUNT(DISTINCT user_id) FROM quiz_step WHERE seq = 1 AND biz_date >= CURDATE() - INTERVAL 6 DAY')[0][0])
    const before = entered()
    await h.registerAndApply(null) // 走完整套问卷并报名
    const after = entered()
    if (after !== before + 1) throw new Error(`答完题后第 1 题进入人数应 +1：之前 ${before}，之后 ${after}`)
    const last = Number(h.sql('SELECT MAX(seq) FROM quiz_step WHERE biz_date = CURDATE()')[0][0])
    if (last < 7) throw new Error('没有记录到最后一题，最大题号：' + last)
    await h.loginOps()
    await ui.goto('/ops/engine/quiz')
    await ui.see('各题进入 / 放弃人数')
    await ui.see('在此放弃')
    await ui.see('第 7 题')
  },
})
