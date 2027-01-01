const fs = require('node:fs')
const path = require('node:path')
const assert = require('node:assert/strict')
const env = process.env
const { chromium } = require(env.EXPERT_PLAYWRIGHT || path.join(env.USERPROFILE,
  '.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'))
const baseURL = 'http://127.0.0.1:5186'
const headed = process.argv.includes('--open')
const output = path.resolve(__dirname, '.local', headed ? 'live' : 'proof')
const shots = {
  ...require('./grades-scenes.cjs'),
  ...require('./paper-scenes.cjs'), ...require('./report-scenes.cjs'), ...require('./video-scenes.cjs')
}
const sequence = ['grades','matrix','graph','bank','focus','report','tasks','overview','correlation','heat','weak','answer','student']
const requested = process.argv.slice(2).filter(s => s !== '--open')
const scenes = requested.length ? requested : sequence
const windows = []
const attempts = []
const results = {}

async function safe(route) {
  const request = route.request()
  const url = new URL(request.url())
  if (url.origin !== baseURL) return route.abort()
  if (['GET','HEAD','OPTIONS'].includes(request.method()) || url.pathname === '/api/auth/login') return route.continue()
  attempts.push([request.method(),url.pathname])
  await route.abort()
}

async function login(username, password) {
  const browser = await chromium.launch({
    executablePath: env.EXPERT_CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe',
    headless: !headed, args: ['--no-first-run','--disable-notifications','--start-maximized','--disable-background-timer-throttling'],
    ignoreDefaultArgs: ['--enable-automation'],
  })
  windows.push(browser)
  const context = await browser.newContext({ baseURL, viewport: headed ? null : { width: 1680, height: 945 },
    locale:'zh-CN', timezoneId:'Asia/Shanghai', serviceWorkers: 'block' })
  context.setDefaultTimeout(30000)
  await context.route('**/*', safe)
  if (username === 'demoTeacher') {
    await context.addInitScript(() => {
      if (location.origin === 'http://127.0.0.1:5186' && !sessionStorage.getItem('teaching-scope-41001'))
        sessionStorage.setItem('teaching-scope-41001','|700')
    })
  }
  const page = await context.newPage()
  await page.goto('/login', { waitUntil: 'domcontentloaded' })
  await page.locator('input[name="account"]').fill(username)
  await page.locator('input[name="password"]').fill(password)
  await page.locator('.login-form button[type="submit"]').click()
  await page.waitForURL(username === 'demo19' ? '**/student/**' : '**/teacher**')
  return { context, page }
}

async function prepare(page, name) {
  try {
    assert(typeof shots[name] === 'function', '未找到对应的镜头脚本')
    results[name] = await shots[name](page)
    await page.mouse.move(3,3)
    await page.evaluate(() => document.fonts.ready)
    await page.waitForTimeout(950)
    console.log(name, JSON.stringify(results[name]))
  } catch (e) {
    results[name] = { error: e.message.slice(0,280), page: new URL(page.url()).pathname }
    console.error(name, results[name])
    process.exitCode = 1
  }
  if (new URL(page.url()).pathname !== '/login') {
    await page.screenshot({ path: path.join(output, name + '.png'), animations: 'disabled', timeout: 16000 })
  }
}

async function main() {
  assert(scenes.every(name => sequence.includes(name)))
  fs.mkdirSync(output, {recursive:true})
  let password = fs.readFileSync(0, 'utf8').trim()
  const sessions = []
  for (const [user,names] of [
    ['demoTeacher', scenes.filter(n => n !== 'student')],
    ['demo19', scenes.filter(n => n === 'student')]
  ]) {
    if (!names.length) continue
    const { context, page } = await login(user,password)
    sessions.push({context,page})
    for (let i=0; i<names.length;) {
      const batch = []
      for (let j=0; j < (headed ? 1 : 3) && i < names.length; j++, i++) {
        const current = i ? await context.newPage() : page
        batch.push(prepare(current,names[i]))
      }
      await Promise.all(batch)
    }
  }
  password = ''
  fs.writeFileSync(path.join(output, requested.length ? 'partial.json' : 'checks.json'),
    JSON.stringify({ results, blocked:attempts },null,2))
  assert.deepEqual(attempts, [], '检测到预置以外的写入请求，已阻止')
  if (headed && !process.exitCode) {
    for (const { context } of sessions) await context.unroute('**/*', safe)
    await sessions[0].page.bringToFront()
    console.log('就绪，关闭两个独立演示窗口即可退出。')
    await Promise.all(windows.map(browser => new Promise(resolve => browser.once('disconnected',resolve))))
  }
}
main().catch(e => {console.error(e.message.slice(0,350)); process.exitCode=1})
  .finally(async () => { for (const browser of windows) await browser.close() })
