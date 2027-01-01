import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import ElementPlus, { ElInputNumber, ElSegmented, ElSelect } from 'element-plus'
import AiPaperDialog from '../src/components/teacher/AiPaperDialog.vue'
import KnowledgeTagInput from '../src/components/teacher/KnowledgeTagInput.vue'
import { teaching } from '../src/stores/teaching'
import type { AiPaperFocus } from '../src/api/papers'

const request = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn() }))
vi.mock('../src/api/request', () => ({ default: request }))
vi.mock('../src/stores/authStorage', () => ({ authState: { user: { id: 11 } } }))
vi.mock('../src/stores/teaching', () => ({ teaching: { classes: [
  { id: 17, className: '甲班', semester: '秋季' }, { id: 22, className: '乙班', semester: '春季' },
] } }))

const point = { nodeId: 63, name: '列表切片', average: 42.5, valid: 8, weakCount: 5, small: false }
const report = { classId: 17, className: '甲班', assessedCount: 6, weakPoints: [point] }
enableAutoUnmount(afterEach)
beforeEach(() => {
  vi.resetAllMocks()
  teaching.classId = 17
  request.post.mockResolvedValue({ data: { id: 88 } })
})

async function openDialog() {
  const view = mount(AiPaperDialog, { global: {
    plugins: [ElementPlus],
    provide: { showTeacherToast: vi.fn() },
    stubs: { ElDialog: { template: '<section><slot/><slot name="footer"/></section>' } },
  } })
  await flushPromises()
  const mode = async (value: AiPaperFocus) => {
    view.getComponent(ElSegmented).vm.$emit('update:modelValue', value)
    await flushPromises()
  }
  const chooseClass = async (id: number) => {
    view.getComponent(ElSelect).vm.$emit('update:modelValue', id)
    await flushPromises()
  }
  const scope = async (ids: number[]) => {
    view.getComponent(KnowledgeTagInput).vm.$emit('update:modelValue', ids)
    await flushPromises()
  }
  const submit = () => view.findAll('button').find(b => b.text() === '生成试卷')!
  return { view, mode, chooseClass, scope, submit }
}

it('keeps the form concise and only warns about the difficulty total when it is invalid', async () => {
  const { view, submit } = await openDialog()
  expect(view.text()).not.toContain('当前合计')
  expect(view.text()).not.toContain('需要等于 100%')
  expect(view.text()).not.toContain('留空可从全课程选题')
  expect(view.text()).not.toContain('覆盖每个所选知识点')
  expect(view.find('.difficulty-error').exists()).toBe(false)
  const ratio = view.findAllComponents(ElInputNumber).find(input => input.props('modelValue') === 40)!
  ratio.vm.$emit('update:modelValue', 30)
  await flushPromises()
  expect(view.get('.difficulty-error').text()).toContain('100%')
  expect(submit().element.disabled).toBe(true)
  await submit().trigger('click')
  expect(request.post).not.toHaveBeenCalled()
  ratio.vm.$emit('update:modelValue', 40)
  await flushPromises()
  expect(view.find('.difficulty-error').exists()).toBe(false)
  expect(submit().element.disabled).toBe(false)
})

it('analyzes the current class automatically and submits only the class, preferences and explicit rules', async () => {
  request.get.mockResolvedValue({ data: { ...report, weakPoints: [
    point, { ...point, nodeId: 75, name: '循环嵌套' },
    { ...point, nodeId: 82, name: '异常处理' }, { ...point, nodeId: 96, name: '函数参数', small: true },
  ] } })
  const { view, mode, scope, submit } = await openDialog()
  expect(request.get).not.toHaveBeenCalled()
  await mode('CLASS_WEAKNESS')
  expect(request.get).toHaveBeenCalledWith('/api/papers/ai-weaknesses', { params: { classId: 17 }, skipGlobalErrorMessage: true })
  const summary = view.get('.analysis')
  expect(summary.findAll('.el-tag').map(tag => tag.text())).toEqual(expect.arrayContaining(['列表切片', '循环嵌套', '异常处理']))
  expect(summary.text()).toMatch(/\+\s*1/)
  expect(summary.text()).not.toContain('函数参数')
  expect(summary.text()).not.toContain('42.5%')
  await summary.findAll('button').find(b => b.text() === '查看详情')!.trigger('click')
  await flushPromises()
  const details = summary.get('.el-table').text()
  expect(details).toContain('函数参数')
  expect(details).toContain('42.5%')
  expect(details).toContain('5/8')
  expect(details).toContain('样本较少')
  await summary.findAll('button').find(b => b.text() === '收起详情')!.trigger('click')
  await flushPromises()
  expect(summary.text()).not.toContain('42.5%')
  await scope([42])
  expect(view.text()).toContain('所选范围未包含班级薄弱点')
  expect(submit().element.disabled).toBe(true)
  await scope([63, 42])
  expect(view.text()).not.toContain('循环嵌套')
  await view.get('textarea').setValue('  侧重代码阅读  ')
  await submit().trigger('click')
  await flushPromises()
  expect(request.post).toHaveBeenCalledWith('/api/papers/ai-generate', {
    focusMode: 'CLASS_WEAKNESS', classId: 17, focusText: '侧重代码阅读',
    paperTitle: 'Python 课程测验', durationMinutes: 60, totalScore: 100, createdBy: 11,
    knowledgeNodeIds: [63, 42], questionTypeCounts: { single: 6, multiple: 2, fill: 4, short: 2 },
    difficultyRatios: { easy: 0.4, medium: 0.4, hard: 0.2 },
  }, expect.objectContaining({ timeout: 195000 }))
  expect(view.emitted('done')).toHaveLength(1)
})

it('explains an unsupported analysis route and retries the selected class after the service is updated', async () => {
  request.get.mockRejectedValueOnce({ response: { status: 405, data: { message: '请求方法不允许' } } })
    .mockResolvedValueOnce({ data: report })
  const { view, mode, submit } = await openDialog()
  await mode('CLASS_WEAKNESS')
  expect(view.text()).toContain('班级分析暂不可用')
  expect(view.text()).not.toContain('请求方法不允许')
  expect(submit().element.disabled).toBe(true)
  await view.findAll('button').find(b => b.text() === '重新分析')!.trigger('click')
  await flushPromises()
  expect(request.get).toHaveBeenCalledTimes(2)
  expect(request.get).toHaveBeenLastCalledWith('/api/papers/ai-weaknesses', expect.objectContaining({ params: { classId: 17 } }))
  expect(view.text()).not.toContain('班级分析暂不可用')
  expect(view.text()).toContain('列表切片')
  expect(submit().element.disabled).toBe(false)
})

it('ignores a stale class response and never reuses its evidence or teacher note', async () => {
  let finish!: (value: unknown) => void
  request.get.mockImplementationOnce(() => new Promise(resolve => { finish = resolve }))
    .mockResolvedValueOnce({ data: { ...report, classId: 22, className: '乙班', weakPoints: [{ ...point, name: '字典遍历' }] } })
  const { view, mode, chooseClass, submit } = await openDialog()
  await mode('CLASS_WEAKNESS')
  expect(submit().element.disabled).toBe(true)
  await view.get('textarea').setValue('甲班补充说明')
  await chooseClass(22)
  finish({ data: report })
  await flushPromises()
  expect(view.text()).toContain('字典遍历')
  expect(view.text()).not.toContain('列表切片')
  await submit().trigger('click')
  expect(request.post.mock.lastCall?.[1]).toMatchObject({ classId: 22, focusMode: 'CLASS_WEAKNESS' })
  expect(request.post.mock.lastCall?.[1]).not.toHaveProperty('focusText')
})

it('blocks generation before selecting a class, on failure, without evidence or with no weak points', async () => {
  teaching.classId = null
  request.get.mockRejectedValueOnce(new Error('分析服务暂不可用'))
    .mockResolvedValueOnce({ data: { ...report, assessedCount: 0, weakPoints: [] } })
    .mockResolvedValueOnce({ data: { ...report, classId: 22, weakPoints: [] } })
  const { view, mode, chooseClass, submit } = await openDialog()
  await mode('CLASS_WEAKNESS')
  expect(request.get).not.toHaveBeenCalled()
  expect(submit().element.disabled).toBe(true)
  await chooseClass(17)
  expect(view.text()).toContain('分析服务暂不可用')
  expect(submit().element.disabled).toBe(true)
  await view.get('.analysis button').trigger('click')
  await flushPromises()
  expect(view.text()).toContain('暂无可分析的考试成绩')
  expect(submit().element.disabled).toBe(true)
  await chooseClass(22)
  expect(view.text()).toContain('未发现明显薄弱点')
  expect(submit().element.disabled).toBe(true)
  expect(request.post).not.toHaveBeenCalled()
})

it('requires a teacher focus, trims it, and keeps the hard scope on failure and retry', async () => {
  request.post.mockRejectedValueOnce(new Error('当前题库无匹配题目'))
  const { view, mode, scope, submit } = await openDialog()
  await mode('TEACHER_FOCUS')
  expect(view.get('textarea').attributes('maxlength')).toBe('300')
  await view.get('textarea').setValue('   ')
  expect(submit().element.disabled).toBe(true)
  await view.get('textarea').setValue('  重点考查字典遍历  ')
  await scope([52])
  await submit().trigger('click')
  await flushPromises()
  expect(view.text()).toContain('当前题库无匹配题目')
  expect(view.emitted('done')).toBeUndefined()
  const payload = request.post.mock.lastCall?.[1]
  expect(payload).toMatchObject({ focusMode: 'TEACHER_FOCUS', focusText: '重点考查字典遍历', knowledgeNodeIds: [52] })
  expect(payload).not.toHaveProperty('classId')
  expect(request.get).not.toHaveBeenCalled()
  await submit().trigger('click')
  await flushPromises()
  expect(request.post.mock.lastCall?.[1]).toEqual(payload)
  expect(view.emitted('done')).toHaveLength(1)
})

it('preserves balanced generation without leaking either mode’s context after switching', async () => {
  request.get.mockResolvedValue({ data: report })
  const { view, mode, submit } = await openDialog()
  expect(submit().element.disabled).toBe(false)
  await mode('TEACHER_FOCUS')
  await view.get('textarea').setValue('考查推导式')
  await mode('CLASS_WEAKNESS')
  expect(view.get('textarea').element.value).toBe('')
  await view.get('textarea').setValue('阅读代码')
  await mode('BALANCED')
  expect(view.find('textarea').exists()).toBe(false)
  await submit().trigger('click')
  const payload = request.post.mock.lastCall?.[1]
  expect(payload.focusMode).toBe('BALANCED')
  expect(payload).not.toHaveProperty('classId')
  expect(payload).not.toHaveProperty('focusText')
})
