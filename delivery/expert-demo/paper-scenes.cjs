const assert = require('node:assert/strict')
const paperTitle = 'Python 循环与函数专项测验'
const prompt = '优先选择考查 range 终点边界和函数返回值的代码阅读题，关注常见错误。'

async function bank(page) {
  await page.goto('/teacher/exams', { waitUntil: 'domcontentloaded' })
  const query = page.getByPlaceholder('题干、解析或 #编号')
  await page.locator('[data-question-type="all"]').click()
  await query.fill('#310')
  await query.blur()
  const question = page.locator('[data-question-id="310"]')
  await question.getByText(/range\(2, 8, 2\)/).first().waitFor()
  const links = question.locator('.question-knowledge')
  await links.getByText(/for循环/).first().waitFor()
  return { id: 310, knowledge: (await links.innerText()).trim() }
}

async function dialog(page) {
  await bank(page)
  await page.getByRole('button', { name: 'AI 组卷', exact: true }).click()
  const panel = page.locator('.ai-paper-dialog')
  await panel.waitFor()
  return panel
}

async function weak(page) {
  const panel = await dialog(page)
  const ready = page.waitForResponse(res => {
    const url = new URL(res.url())
    return url.pathname === '/api/papers/ai-weaknesses' && url.searchParams.get('classId') === '700'
  })
  await panel.getByText('班级薄弱点', { exact: true }).click()
  const select = panel.locator('.class-select')
  if (!(await select.innerText()).includes('演示 01 班')) {
    await select.click()
    await page.getByRole('option', { name: /演示 01 班/ }).click()
  }
  const { data } = await (await ready).json()
  assert.equal(data.className, 'Python 数据分析 · 演示 01 班')
  await panel.getByRole('button', { name: '查看详情' }).click()
  const row = panel.locator('tr.el-table__row').first()
  await row.waitFor()
  const point = data.weakPoints[0]
  const displayed = (await row.innerText()).replace(/\s/g, '')
  assert(displayed.includes(point.name) && displayed.includes(point.average + '%')
    && displayed.includes(point.weakCount + '/' + point.valid + '人'), '班级薄弱点数据与画面不一致')
  return { assessed: data.assessedCount, weak: data.weakPoints.length, first: point }
}

async function focus(page) {
  await weak(page)
  const panel = page.locator('.ai-paper-dialog')
  await panel.getByText('教师定向', { exact: true }).click()
  await panel.locator('.class-select').waitFor({ state: 'detached' })
  await panel.getByPlaceholder('Python 基础测验').fill(paperTitle)
  const text = panel.locator('.focus-section textarea')
  await text.fill(prompt)
  const counts = panel.locator('.ai-type-grid:not(.difficulty-ratio-grid) input')
  for (const [i,n] of [5, 0, 0, 0].entries()) {
    await counts.nth(i).fill(String(n))
    await counts.nth(i).blur()
  }
  await panel.getByText('全部知识点', { exact: true }).first().waitFor()
  const values = await panel.locator('.el-input-number input').evaluateAll(inputs => inputs.map(el => Number(el.value)))
  assert.deepEqual(values, [5,60,100,5,0,0,0,40,40,20])
  assert.equal(await text.inputValue(), prompt)
  assert.equal(await panel.getByPlaceholder('Python 基础测验').inputValue(), paperTitle)
  assert(await panel.getByRole('button', { name: '生成预览', exact: true }).isEnabled())
  return { title: paperTitle, mode: '教师定向', prompt, values, scope: '全部知识点', generated: false }
}
module.exports = { bank, weak, focus }
