// Prepare an authenticated teacher page for each video scene. No student events
// are sent by the teacher's native player, and no publish controls are used.
const assert = require('node:assert/strict')

const title = 'Python 微课 · 循环边界与函数返回值'
const exam = '数据分析综合测验'

async function visit(page, taskOnly = true) {
  const [response] = await Promise.all([
    page.waitForResponse(r => {
      const url = new URL(r.url())
      return r.request().method() === 'GET' && url.pathname === '/api/video-study'
        && url.searchParams.get('classId') === '700'
    }),
    page.goto('/teacher/video-study?classId=700' + (taskOnly ? '&taskId=71022' : ''), { waitUntil: 'domcontentloaded' }),
  ])
  const { data } = await response.json()
  assert.equal(data?.className, 'Python 数据分析 · 演示 01 班', '视频分析教学班不匹配')
  const row = page.locator('.study-page .el-table__body tr').filter({ hasText: title })
  await row.waitFor({ state: 'visible' })
  const video = data.videos.find(v => v.asset.title === title)
  assert(video?.asset.tasks.length, '微课未关联任务')
  assert(video.asset.tasks.some(t => t.id === 71022 && t.title === '课前视频 · 循环与函数'))
  return { data, row, video }
}

async function overview(page) {
  const { row, video } = await visit(page)
  const { expected, completed, learning, untouched, completion, average } = video.stats
  assert.equal(expected, completed + learning + untouched)
  await page.locator('.study-page .vs-numbers').waitFor()
  await page.locator('.study-page .chart-frame canvas').first().waitFor()
  assert((await row.innerText()).includes(completion + '%'), '完成率显示与接口不一致')
  return { expected, completed, learning, untouched, completion, average }
}

async function heat(page) {
  const { row } = await visit(page)
  await row.getByRole('button', { name: '查看热力图' }).click()
  const panel = page.locator('.timeline-panel')
  await panel.waitFor()
  if (await panel.locator('.heat-metrics').isVisible()) {
    await panel.locator('.heat-metrics').getByText('重复观看', { exact: true }).click()
  } else {
    await panel.locator('.heat-select').click()
    await page.getByRole('option', { name: '重复观看', exact: true }).click()
  }
  const video = page.locator('.player-panel video')
  await page.waitForFunction(() => {
    const player = document.querySelector('.player-panel video')
    return player?.error || player?.readyState >= 2
  })
  const info = await video.evaluate(v => ({ duration: v.duration, error: v.error?.message }))
  assert(!info.error && Math.abs(info.duration - 240) < 1, info.error || '微课时长不符')
  // Verify actual playback on the teacher's player, then leave it paused.
  const played = await video.evaluate(async v => {
    const before = v.currentTime
    const muted = v.muted
    let timer
    try {
      v.muted = true
      await Promise.race([
        v.play().then(() => new Promise(resolve => setTimeout(resolve, 350))),
        new Promise((_, reject) => { timer = setTimeout(() => reject(new Error('播放超时')), 10000) }),
      ])
      return v.currentTime - before
    } finally {
      clearTimeout(timer)
      v.pause()
      v.muted = muted
    }
  })
  assert(played > 0, '微课未实际播放')
  const tiles = panel.locator('.axis button.tile')
  assert.equal(await tiles.count(), 24, '微课未按 10 秒分段')
  const target = tiles.nth(9)
  assert.equal(await target.getAttribute('aria-label'), '定位至 01:30')
  await target.click()
  await page.waitForFunction(() => {
    const v = document.querySelector('.player-panel video')
    return v && !v.seeking && v.readyState >= 2 && Math.abs(v.currentTime - 90) < 0.1
  })
  await page.mouse.move(2, 2)
  const segment = panel.locator('[aria-label="片段观看统计"]')
  const interval = await segment.locator('.interval dd').textContent()
  assert.equal(interval.trim(), '01:30–01:40')
  const reviewers = await segment.locator('div').filter({ has: page.getByText('重复观看人数', { exact: true }) })
    .locator('dd').innerText()
  await page.locator('.video-analysis').evaluate(el => el.scrollIntoView({ block: 'center' }))
  return { duration: info.duration, played, position: await video.evaluate(v => v.currentTime),
    interval, reviewers: parseInt(reviewers, 10), marker: await page.locator('.player-panel .position').innerText() }
}

async function correlation(page) {
  const { data } = await visit(page, false)
  const match = data.exams.find(e => e.title === exam)
  assert(match, '缺少数据分析综合测验')
  await page.getByRole('tab', { name: '学习行为与成绩' }).click()
  const stats = page.locator('.study-page .analysis-block.stat')
  // Wait for the component's automatic initial selection to settle.
  await stats.waitFor()
  const heading = page.getByRole('heading', { name: exam, exact: true })
  if (!await heading.isVisible()) {
    await page.locator('.study-page .vs-tools .el-select').first().click()
    await page.getByRole('option', { name: exam, exact: true }).click()
  }
  await heading.waitFor()
  await stats.waitFor()
  await page.locator('.study-page .vs-pair .chart-frame canvas').first().waitFor()
  await page.mouse.move(2, 2)
  const samples = await stats.locator('div').filter({ hasText: '有效样本' }).locator('b').innerText()
  const pearson = Number(await stats.locator('strong').innerText())
  assert(Number.isFinite(pearson), '无法计算相关系数')
  return { examId: match.id, exam, samples, pearson }
}

module.exports = { overview, heat, correlation }
