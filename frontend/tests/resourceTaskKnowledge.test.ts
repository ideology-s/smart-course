import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import ElementPlus, { ElButton, ElSelect, ElCheckboxGroup, ElInput } from 'element-plus'
import TeacherResourcesView from '../src/views/teacher/TeacherResourcesView.vue'
import TeacherTasksView from '../src/views/teacher/TeacherTasksView.vue'
import KnowledgeTagInput from '../src/components/teacher/KnowledgeTagInput.vue'
import { teaching } from '../src/stores/teaching'
import { authState } from '../src/stores/authStorage'
import { clearKnowledge } from '../src/stores/knowledgeHub'

const request = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn(), put: vi.fn() }))
const route = vi.hoisted(() => ({ query: {} as Record<string, string> }))
vi.mock('../src/api/request', () => ({ default: request }))
vi.mock('echarts', () => ({}))
vi.mock('vue-router', () => ({ useRoute: () => route, useRouter: () => ({ replace: vi.fn() }) }))
enableAutoUnmount(afterEach)

const global = { plugins: [ElementPlus], provide: { showTeacherToast: vi.fn() }, stubs: { ElDatePicker: true } }
const records = [
  { id: 2, classId: 20, resourceTitle: '列表课件', resourceType: 'PDF', fileName: '列表.pdf', knowledgeNodeIdsJson: '[13,27]' },
  { id: 8, classId: 20, resourceTitle: '推导式', resourceType: 'PDF', fileName: '推导式.pdf', knowledgeNodeIdsJson: '[27,52]' },
]
const papers = [
  { id: 6, paperTitle: '测验', status: 'READY', revision: 1, hasContentSnapshot: true, hasSnapshot: true, knowledgeNodeIds: [13, 27, 13], questions: [{ knowledgeNodeIds: [13, 27], validKnowledgeNodeIds: [13, 27] }] },
  { id: 9, paperTitle: '综合测验', status: 'READY', revision: 1, hasContentSnapshot: true, hasSnapshot: true, knowledgeNodeIds: [27, 52], questions: [{ knowledgeNodeIds: [27, 52], validKnowledgeNodeIds: [27, 52] }] },
]
beforeEach(() => {
  vi.resetAllMocks()
  clearKnowledge()
  route.query = { knowledgeNodeId: '13' }
  authState.user = { id: 21, username: 'teacher', realName: 'teacher', userType: 'TEACHER',
    email: '', avatarUrl: '', profile: {} }
  teaching.course = {
    id: 28, courseName: 'Python', courseCode: 'P', revision: 1, canEdit: false,
    catalogNodes: [{ id: 101, courseId: 28, title: '基础', nodeType: '章', parentId: null,
      code: 'C', published: true, sortOrder: 1 }],
  }
  teaching.classes = [{ id: 20, teacherId: 21, className: '试验班', semester: '春季', courseInfoJson: '{}',
    startDate: '', endDate: '', status: 'OPEN', inviteCode: '', createdAt: '' }]
  request.get.mockImplementation(async (url: string) => {
    if (url === '/api/knowledge/graph') return { data: {
      nodes: ['列表', '循环', '条件判断'].map((name, i) => ({ id: [13, 27, 52][i], courseId: 28,
        catalogNodeId: 101, status: 'CONFIRMED', nodeName: name })), edges: [], counts: {},
    } }
    if (url === '/api/resources') return { data: { records, total: records.length } }
    if (url === '/api/videos') return { data: [{ id: 2, title: '独立视频', classId: 20, fileName: 'demo.mp4', knowledgeNodeIdsJson: '[13]' }] }
    if (url === '/api/papers') return { data: papers }
    if (url === '/api/tasks') return { data: { records: [
      { id: 1, classId: 20, taskTitle: '试卷关联的任务', taskType: 'EXAM', paperId: 6, knowledgeNodeIdsJson: '[52]' },
      { id: 2, classId: 20, taskTitle: '无关联的任务', taskType: 'HOMEWORK', knowledgeNodeIdsJson: '[]' },
      { id: 3, classId: 20, taskTitle: '视频课', taskType: 'VIDEO', knowledgeNodeIdsJson: '[]' },
      { id: 4, classId: 20, taskTitle: '循环作业', taskType: 'HOMEWORK', knowledgeNodeIdsJson: '[]' },
    ] } }
    if (url.startsWith('/api/tasks/')) return { data: [] }
    throw new Error('Unexpected GET ' + url)
  })
})
it('filters resource and standalone video records sharing a numeric ID and updates only the video', async () => {
  const page = mount(TeacherResourcesView, { global })
  await flushPromises()
  expect(page.text()).toContain('列表课件')
  const headings = page.findAll('th').map(cell => cell.text())
  expect(headings).toContain('教学班')
  expect(headings).toContain('学期')
  const cells = page.find('tbody tr').findAll('td').map(cell => cell.text())
  expect(cells[headings.indexOf('教学班')]).toBe('试验班')
  expect(cells[headings.indexOf('学期')]).toBe('春季')
  expect(page.text()).toContain('独立视频')
  expect(page.text()).not.toContain('推导式.pdf')
  const button = (title: string) => page.findAllComponents(ElButton).find(item => item.text() === title)!
  await button('管理视频知识点').trigger('click')
  await flushPromises()
  const picker = page.findAllComponents(KnowledgeTagInput).find(item => !item.props('compact'))!
  expect(picker.props('modelValue')).toEqual([13])
  picker.vm.$emit('update:modelValue', [13, 52])
  await button('保存').trigger('click')
  await flushPromises()
  expect(request.put).toHaveBeenCalledExactlyOnceWith('/api/videos/2', { knowledgeNodeIds: [13, 52] })
})
it('keeps a single upload title and a file drop target for each upload mode', async () => {
  const page = mount(TeacherResourcesView, { global })
  await flushPromises()
  for (const [action, title] of [['上传资源', '上传资源'], ['批量上传', '批量上传资源']]) {
    await page.findAllComponents(ElButton).find(item => item.text() === action)!.trigger('click')
    await flushPromises()
    const dialog = page.findAll('.resource-dialog').find(item => item.find('.el-dialog__title').text() === title)!
    expect(dialog.get('.resource-import-panel').text()).not.toContain('课程资源')
    expect(dialog.get('.el-upload-dragger').text()).toContain('点击或拖入')
    await dialog.findAll('button').find(item => item.text() === '取消')!.trigger('click')
  }
})

it('restores PDF tags and avoids overwriting unchanged associations in a metadata update', async () => {
  const page = mount(TeacherResourcesView, { global })
  await flushPromises()
  const button = (title: string) => page.findAllComponents(ElButton).find(item => item.text() === title)!
  await button('详情').trigger('click')
  await flushPromises()
  await button('编辑').trigger('click')
  const picker = page.findAllComponents(KnowledgeTagInput).find(item => !item.props('compact'))!
  expect(picker.props('modelValue')).toEqual([13, 27])
  page.findAllComponents(ElInput).find(item => item.props('modelValue') === '列表课件')!.vm.$emit('update:modelValue', '新标题')
  await button('保存').trigger('click')
  await flushPromises()
  expect(request.put.mock.calls[0][0]).toBe('/api/resources/2')
  const payload = JSON.parse(JSON.stringify(request.put.mock.calls[0][1]))
  expect(payload.resourceTitle).toBe('新标题')
  expect(payload).not.toHaveProperty('knowledgeNodeIds')
  expect(request.post).not.toHaveBeenCalled()
})
it('filters indirect task links, suggests exam tags and preserves manual choices on paper changes', async () => {
  route.query = { ...route.query, action: 'publish-paper', paperId: '6' }
  const page = mount(TeacherTasksView, { global })
  await flushPromises()
  expect(page.text()).toContain('试卷关联的任务')
  expect(page.text()).not.toContain('无关联的任务')
  const picker = page.findAllComponents(KnowledgeTagInput).find(item => !item.props('compact'))!
  expect(picker.props('modelValue')).toEqual([13, 27])
  picker.vm.$emit('update:modelValue', [13])
  expect(page.text()).not.toContain('来自试卷或资源，可修改')
  expect(page.text()).not.toContain('试卷满分')
  const source = page.get('.paper-select-panel').getComponent(ElSelect)
  source.vm.$emit('update:modelValue', 9)
  await flushPromises()
  expect(picker.props('modelValue')).toEqual([13])
  await page.findAllComponents(ElButton).find(item => item.text() === '追加来源知识点')!.trigger('click')
  expect(picker.props('modelValue')).toEqual([13, 27, 52])
})
it('combines resource tags, then keeps an explicit manual clear', async () => {
  route.query = { action: 'publish' }
  const page = mount(TeacherTasksView, { global })
  await flushPromises()
  await page.findAll('button').find(item => item.text() === '教学资源')!.trigger('click')
  const picker = page.findAllComponents(KnowledgeTagInput).find(item => !item.props('compact'))!
  const resources = page.findAllComponents(ElCheckboxGroup).find(item => item.classes().includes('resource-mini-list'))!
  resources.vm.$emit('update:modelValue', ['2', '8'])
  await flushPromises()
  expect(picker.props('modelValue')).toEqual([13, 27, 52])
  picker.vm.$emit('update:modelValue', [])
  resources.vm.$emit('update:modelValue', ['2'])
  await flushPromises()
  expect(picker.props('modelValue')).toEqual([])
})

it('shows one task type at a time, groups all tasks before paging and counts search matches', async () => {
  route.query = {}
  const page = mount(TeacherTasksView, { global })
  await flushPromises()
  const titles = () => page.findAll('.task-title-cell strong').map(item => item.text())
  const tab = (type: string) => page.get('[data-task-type="' + type + '"]')
  expect(titles()).toEqual(['无关联的任务', '循环作业'])
  expect(tab('homework').get('span').text()).toBe('2')
  await tab('exam').trigger('click')
  expect(titles()).toEqual(['试卷关联的任务'])
  await tab('all').trigger('click')
  expect(titles()).toEqual(['无关联的任务', '循环作业', '试卷关联的任务', '视频课'])
  await page.get('.filter-form input[placeholder^="搜索任务"]').setValue('循环作业')
  expect(titles()).toEqual(['循环作业'])
  expect(tab('homework').get('span').text()).toBe('1')
  expect(tab('exam').get('span').text()).toBe('0')
  await tab('video').trigger('click')
  expect(titles()).toEqual([])
  await page.findAllComponents(ElButton).find(item => item.text() === '重置')!.trigger('click')
  expect(titles()).toEqual(['视频课'])
})
