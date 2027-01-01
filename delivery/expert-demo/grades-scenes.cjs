'use strict'

const assert = require('node:assert/strict')
const exam = '控制结构随堂测验'
const className = 'Python 数据分析 · 演示 01 班'
const scope = '/teacher/grades?classId=700&taskId=19'

// Observe the data loaded by the page, keeping every screen scoped to the same quiz.
async function read(page, path, interact, params = {}) {
  const [response] = await Promise.all([
    page.waitForResponse(r => {
      const url = new URL(r.url())
      return r.request().method() === 'GET' && url.pathname === path &&
        url.searchParams.get('classId') === '700' && url.searchParams.get('taskId') === '19' &&
        Object.entries(params).every(([key, value]) => url.searchParams.get(key) === value)
    }),
    interact(),
  ])
  const { data } = await response.json()
  assert.ok(data, `读取失败 ${path}`)
  return data
}

async function grades(page) {
  const book = await read(page, '/api/gradebook', () =>
    page.goto(scope + '&tab=tasks&minScore=86&maxScore=86', { waitUntil: 'domcontentloaded' }),
    { minScore: '86', maxScore: '86' })
  assert.equal(book.className, className)
  const task = book.tasks.find(t => t.taskTitle === exam)
  assert.equal(task?.taskId, 19)
  assert.equal(book.total, 2)
  const participants = book.students.map(s => s.name).sort()
  assert.deepEqual(participants, ['学生15号', '学生19号'])
  const filters = page.locator('.grade-filters')
  await filters.getByRole('heading', { name: exam }).waitFor()
  for (const label of ['最低分', '最高分']) {
    assert.equal(Number(await filters.getByPlaceholder(label).inputValue()), 86)
  }
  const rows = page.locator('.analysis-records tr.el-table__row')
  for (const name of participants) {
    const row = rows.filter({ hasText: name })
    await row.waitFor()
    assert.match(await row.innerText(), /86\s*\/\s*100/)
  }
  assert.equal(await rows.count(), 2)
  await rows.last().scrollIntoViewIfNeeded()
  return { exam, participants, scores: book.students.map(s => s.record.score), graded: task.graded }
}

async function mastery(page, tab) {
  const board = await read(page, '/api/mastery', () =>
    page.goto(scope + '&tab=mastery', { waitUntil: 'domcontentloaded' }))
  assert.equal(board.className, className)
  assert.equal(board.individual, false)
  assert.ok(board.tasks.some(t => t.id === 19 && t.title === exam), '考核范围不符')
  await page.locator('.mastery nav').getByRole('button', { name: tab, exact: true }).click()
  return board
}

async function matrix(page) {
  const board = await mastery(page, '热力图')
  const search = page.locator('.mastery .filter').getByPlaceholder('姓名或学号')
  const keyword = '学生1'
  const data = await read(page, '/api/mastery/heatmap', () => search.fill(keyword), { keyword })
  await search.blur()
  const chart = page.locator('.heatmap .matrix')
  await chart.locator('canvas').first().waitFor()
  const columns = board.nodes.filter(n => n.stats.valid)
  const topics = ['for循环', '函数定义与调用'].map(name => columns.find(n => n.name === name))
  assert.ok(topics.every(Boolean), '没有找到本次测验的循环或函数知识点')
  const numbers = ['学生15号', '学生19号'].map(name => {
    const row = data.rows.find(r => r.student.name === name)
    assert.ok(row, `未找到 ${name}`)
    const values = topics.map(node => row.cells[node.id]?.mastery)
    return { name, row: data.rows.indexOf(row) + 1, values }
  })
  assert.deepEqual(numbers.map(n => n.values), [[100, 65], [75, 90]])
  const positions = topics.map(node => columns.indexOf(node) + 1)
  const visible = await page.locator('.heatmap .step span').first().innerText()
  assert.ok(Number(visible.match(/–(\d+)/)?.[1]) >= Math.max(...positions), '热力图宽度不足')
  await chart.evaluate(el => el.scrollIntoView({ block: 'center', behavior: 'instant' }))
  return { exam, keyword, columns: positions, numbers }
}

async function answer(page) {
  await page.goto('/teacher/tasks/19/submissions?studentId=700019&fromGrades=1', { waitUntil: 'domcontentloaded' })
  const paper = page.locator('.exam-paper-sheet')
  await paper.waitFor()
  assert.equal((await page.locator('.submission-name h2').innerText()).trim(), '学生19号')
  assert.equal((await page.locator('.submission-topbar strong').first().innerText()).trim(), exam)
  const all = paper.getByRole('button', { name: /^全部/ })
  if (await all.isVisible()) await all.click()
  const question = paper.locator('.exam-question[aria-label="第 3 题"]')
  await question.waitFor()
  await question.evaluate(el => el.scrollIntoView({ block: 'center', behavior: 'instant' }))
  assert.match(await question.locator('.exam-stem').innerText(), /range\(2,\s*8,\s*2\)/)
  const score = await question.locator('.exam-question-head strong').innerText()
  assert.match(score, /^0\s*\/\s*10/)
  const selected = await question.locator('.student-answer').innerText()
  const reference = await question.locator('.reference-answer').innerText()
  assert.match(selected, /对|正确/)
  assert.match(reference, /错/)
  return { exam, questionId: await question.getAttribute('data-question-id'), score, selected, reference }
}

async function graph(page) {
  const board = await mastery(page, '知识图谱')
  const chapter = board.chapters.find(c => c.name.includes('运算符与控制结构'))
  const loop = board.nodes.find(n => n.name === 'for循环' && n.chapterId === chapter?.id)
  assert.ok(loop, '未找到运算符与控制结构下的 for循环')
  const graph = page.locator('.mastery-graph')
  await graph.locator(`button[data-graph-chapter="${chapter.id}"]`).click()
  const node = graph.locator(`button[data-node-id="${loop.id}"]`)
  const detail = await read(page, `/api/mastery/nodes/${loop.id}`, () => node.click())
  const stats = detail.node.stats
  assert.equal(stats.valid, 29)
  assert.ok(Math.abs(stats.average - 75.86) < 0.01)
  const readings = page.locator('.mastery-drill .readings')
  await readings.waitFor()
  // The drawer is attached before its slide-in transition has reached the viewport.
  await page.waitForFunction(() => {
    const drawer = document.querySelector('.mastery-drill')
    if (!drawer) return false
    const box = drawer.getBoundingClientRect()
    return box.width > 0 && box.right <= window.innerWidth + 1
      && !drawer.getAnimations().some(animation => animation.playState === 'running')
  })
  assert.match(await readings.innerText(), /75\.86%/)
  assert.match(await readings.innerText(), /29\s*\/\s*30/)
  return { exam, node: loop.name, average: stats.average, valid: stats.valid, total: stats.total }
}

module.exports = { grades, matrix, answer, graph }
