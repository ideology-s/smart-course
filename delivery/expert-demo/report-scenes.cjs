'use strict'

const assert = require('node:assert/strict')
const title = 'Python 数据清洗实验报告'
const filename = 'Python数据清洗实验报告.pdf'
const keyword = '数据清洗'

// Both sessions are authenticated by the caller. This scene never invokes an assessment.
async function report(page, { taskId = 71020, studentId = 700019 } = {}) {
  await page.goto(`/teacher/tasks/${taskId}/submissions?studentId=${studentId}`, { waitUntil: 'domcontentloaded' })
  const work = page.locator('.submission-content-panel .work')
  const source = work.locator('.source')
  const review = work.locator('.review')
  const evaluateButton = review.getByRole('button', { name: '一键评估', exact: true })
  await evaluateButton.waitFor({ state: 'visible', timeout: 30000 })
  assert.equal((await page.locator('.submission-topbar strong').first().innerText()).trim(), title)
  assert.equal((await page.locator('.submission-name h2').innerText()).trim(), '学生19号')
  await page.locator('.profile-status-group').getByText('待批改', { exact: true }).waitFor()
  assert.equal((await source.locator('header b').innerText()).trim(), filename)
  await source.getByRole('button', { name: '原件', exact: true }).waitFor()
  const paper = source.locator('.paper')
  assert.deepEqual(await paper.locator('small').allInnerTexts(), ['PDF 第 1 页', 'PDF 第 2 页'])
  const pages = await paper.locator('pre').allTextContents()
  assert.ok(pages.length === 2 && pages.every(text => text.trim().length > 0), '报告两页应均有可读正文')
  assert.match(pages.join(''), /清洗/)
  assert.match(pages[1], /115/)
  const [original] = await Promise.all([
    page.waitForResponse(r => new URL(r.url()).pathname.endsWith('.pdf') && [200,206].includes(r.status())),
    source.getByRole('button', { name: '原件', exact: true }).click(),
  ])
  assert.match(original.headers()['content-type'], /pdf/i)
  await source.locator('iframe').waitFor()
  await source.getByRole('button', { name: '正文', exact: true }).click()
  await paper.locator('pre').first().waitFor()
  assert.equal((await review.locator('.ai-status').innerText()).trim(), '未评估')
  assert.equal(await review.locator('.final input').inputValue(), '', '教师评分应为空')
  assert.equal(await review.locator('#student-comment').inputValue(), '', '教师评语应为空')
  assert.equal(await review.locator('#grading-note').inputValue(), '', '批改要求应为空')
  assert.ok(await evaluateButton.isEnabled(), '智能批改不可用')
  await review.getByRole('button', { name: '评分标准', exact: true }).click()
  const rubric = page.getByRole('dialog', { name: '任务评分标准' })
  await rubric.locator('.rubric-form .el-switch.is-checked').waitFor()
  const weights = await rubric.locator('.weights input').evaluateAll(fields => fields.map(i => Number(i.value)))
  assert.deepEqual(weights, [30,25,30,15])
  assert(await rubric.getByRole('button', { name: '保存标准' }).isEnabled())
  await rubric.locator('.el-dialog__footer').getByRole('button', { name: '关闭' }).click()
  await rubric.waitFor({state:'hidden'})
  return { taskId, studentId, pdfPages: pages.length, status: '待批改', ai: '未评估', score: null, weights }
}

// Re-enter after publication to refresh the gradebook and restore the search.
async function student(page) {
  await page.goto('/student/grades', { waitUntil: 'domcontentloaded' })
  const records = page.locator('article.records')
  const search = records.getByPlaceholder('搜索任务名称')
  await search.waitFor({ timeout: 30000 })
  assert.equal(await page.getByRole('tab', { name: '我的成绩' }).getAttribute('aria-selected'), 'true')
  await search.fill(keyword)
  await search.blur()
  const row = records.locator('tr.el-table__row, .mobile-tasks > section')
    .filter({ has: page.getByText(title, { exact: true }) })
  await row.waitFor({ state: 'visible' })
  const status = (await row.innerText()).match(/待批改|成绩暂未发布|已发布|成绩已更正/)?.[0]
  assert.ok(status, '请核对学生19号提交状态')
  const published = status === '已发布' || status === '成绩已更正'
  const details = row.getByRole('button', { name: '查看详情', exact: true })
  assert.equal(await details.isVisible(), published, '成绩详情入口与发布状态不一致')
  await records.evaluate(el => el.scrollIntoView({ block: 'center', behavior: 'instant' }))
  return { keyword, title, status, published }
}

async function tasks(page) {
  await page.goto('/teacher/tasks', { waitUntil: 'domcontentloaded' })
  const search = page.getByPlaceholder('搜索任务名称 / 章节 / 关联内容')
  await page.locator('[data-task-type="all"]').click()
  await search.fill(keyword)
  await search.press('Enter')
  const row = page.locator('.task-table tr.el-table__row').filter({ hasText: title })
  await row.waitFor()
  await row.getByRole('button', { name: '详情', exact: true }).waitFor()
  assert.match(await row.innerText(), /1\s*\/\s*30/)
  return { title, ready: true }
}
module.exports = { report, student, tasks }
