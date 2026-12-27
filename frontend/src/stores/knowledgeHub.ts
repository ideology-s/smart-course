import { computed, ref } from 'vue'

export type KnowledgeDifficulty = '入门' | '基础' | '进阶' | '综合'
export type KnowledgeEntityType = 'resource' | 'task' | 'question'

export interface SharedKnowledgeNode {
  id: number
  courseId: number
  courseName: string
  catalogNodeId?: number
  chapter: string
  name: string
  code: string
  description: string
  difficulty: KnowledgeDifficulty
  parentId?: number
  sourceType: 'MANUAL' | 'AI' | 'SEED'
  status: 'DRAFT' | 'CONFIRMED'
}

export interface KnowledgeAssociation {
  entityType: KnowledgeEntityType
  entityId: string
  title: string
  courseName: string
  chapter: string
  nodeIds: number[]
}

const nodeStorageKey = 'smart-course-knowledge-nodes-v1'
const associationStorageKey = 'smart-course-knowledge-associations-v1'

const seedNodes: SharedKnowledgeNode[] = [
  { id: 1, courseId: 1, courseName: 'Python编程与数据分析基础', catalogNodeId: 101, chapter: '第1章 课程导入', name: 'Python简介', code: 'PY-01-01', description: '了解 Python 的特点、应用场景与课程学习路径。', difficulty: '入门', sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 2, courseId: 1, courseName: 'Python编程与数据分析基础', catalogNodeId: 101, chapter: '第1章 课程导入', name: '解释器', code: 'PY-01-02', description: '理解解释执行过程以及 Python 解释器的作用。', difficulty: '入门', parentId: 1, sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 3, courseId: 1, courseName: 'Python编程与数据分析基础', catalogNodeId: 103, chapter: '第1章 课程导入', name: '开发环境', code: 'PY-01-03', description: '完成 Python、Anaconda 与 IDE 开发环境配置。', difficulty: '基础', parentId: 1, sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 4, courseId: 1, courseName: 'Python编程与数据分析基础', catalogNodeId: 102, chapter: '第1章 课程导入', name: '课程目标', code: 'PY-01-04', description: '掌握课程能力目标和学习要求。', difficulty: '入门', parentId: 1, sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 5, courseId: 1, courseName: 'Python编程与数据分析基础', catalogNodeId: 103, chapter: '第1章 课程导入', name: 'Python安装', code: 'PY-01-05', description: '完成 Python 运行环境安装与验证。', difficulty: '基础', parentId: 3, sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 6, courseId: 1, courseName: 'Python编程与数据分析基础', catalogNodeId: 104, chapter: '第2章 变量与数据类型', name: '变量', code: 'PY-02-01', description: '理解变量绑定、命名和赋值机制。', difficulty: '基础', parentId: 1, sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 7, courseId: 1, courseName: 'Python编程与数据分析基础', catalogNodeId: 104, chapter: '第2章 变量与数据类型', name: '数据类型', code: 'PY-02-02', description: '掌握数字、字符串、布尔值和类型转换。', difficulty: '基础', parentId: 6, sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 8, courseId: 1, courseName: 'Python编程与数据分析基础', catalogNodeId: 104, chapter: '第2章 变量与数据类型', name: '表达式', code: 'PY-02-03', description: '使用运算符构造表达式并理解优先级。', difficulty: '基础', parentId: 7, sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 9, courseId: 1, courseName: 'Python编程与数据分析基础', catalogNodeId: 105, chapter: '第2章 变量与数据类型', name: '变量命名', code: 'PY-02-04', description: '遵循 Python 命名规范编写可读代码。', difficulty: '基础', parentId: 6, sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 10, courseId: 1, courseName: 'Python编程与数据分析基础', chapter: '第3章 控制结构', name: '条件控制', code: 'PY-03-01', description: '使用 if、elif 和 else 表达分支逻辑。', difficulty: '基础', parentId: 8, sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 11, courseId: 1, courseName: 'Python编程与数据分析基础', chapter: '第3章 控制结构', name: '循环结构', code: 'PY-03-02', description: '使用 for 与 while 完成重复性任务。', difficulty: '进阶', parentId: 10, sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 12, courseId: 1, courseName: 'Python编程与数据分析基础', chapter: '第4章 函数与模块', name: '函数基础', code: 'PY-04-01', description: '通过函数封装逻辑并理解参数和返回值。', difficulty: '进阶', parentId: 11, sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 13, courseId: 1, courseName: 'Python编程与数据分析基础', chapter: '第6章 文件与异常', name: '异常处理', code: 'PY-06-01', description: '通过异常捕获提高程序健壮性。', difficulty: '进阶', parentId: 12, sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 14, courseId: 1, courseName: 'Python编程与数据分析基础', chapter: '第6章 文件与异常', name: '文件读写', code: 'PY-06-02', description: '完成文本和结构化文件的读取与写入。', difficulty: '进阶', parentId: 12, sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 101, courseId: 2, courseName: '数据结构', catalogNodeId: 301, chapter: '线性表', name: '线性表', code: 'DS-01-01', description: '理解线性结构的逻辑特征和基本操作。', difficulty: '基础', sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 102, courseId: 2, courseName: '数据结构', catalogNodeId: 301, chapter: '线性表', name: '顺序表', code: 'DS-01-02', description: '掌握线性表的顺序存储结构。', difficulty: '进阶', parentId: 101, sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 103, courseId: 2, courseName: '数据结构', catalogNodeId: 301, chapter: '线性表', name: '链表', code: 'DS-01-03', description: '掌握链式存储与节点操作。', difficulty: '进阶', parentId: 101, sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 201, courseId: 3, courseName: '软件工程经济学', catalogNodeId: 201, chapter: '课程导引', name: '成本', code: 'SE-01-01', description: '理解软件项目成本构成与估算方式。', difficulty: '基础', sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 202, courseId: 3, courseName: '软件工程经济学', catalogNodeId: 201, chapter: '课程导引', name: '收益', code: 'SE-01-02', description: '分析软件项目收益及其实现方式。', difficulty: '基础', parentId: 201, sourceType: 'SEED', status: 'CONFIRMED' },
  { id: 203, courseId: 3, courseName: '软件工程经济学', catalogNodeId: 201, chapter: '课程导引', name: '现金流', code: 'SE-01-03', description: '描述项目周期中的现金流入与流出。', difficulty: '进阶', parentId: 201, sourceType: 'SEED', status: 'CONFIRMED' },
]

const seedAssociations: KnowledgeAssociation[] = [
  { entityType: 'resource', entityId: '1', title: 'Python课程导学', courseName: 'Python编程与数据分析基础', chapter: '第1章 课程导入', nodeIds: [1, 4] },
  { entityType: 'resource', entityId: '2', title: '开发环境安装指南', courseName: 'Python编程与数据分析基础', chapter: '第1章 课程导入', nodeIds: [3, 5] },
  { entityType: 'resource', entityId: '4', title: '变量与数据类型PPT', courseName: 'Python编程与数据分析基础', chapter: '第2章 变量与数据类型', nodeIds: [6, 7, 8] },
  { entityType: 'task', entityId: '1', title: '第3章循环结构测验', courseName: 'Python编程与数据分析基础', chapter: '第3章 控制结构', nodeIds: [10, 11] },
  { entityType: 'task', entityId: '2', title: '变量命名练习', courseName: 'Python编程与数据分析基础', chapter: '第2章 变量与数据类型', nodeIds: [6, 9] },
  { entityType: 'question', entityId: '1', title: '函数定义关键字', courseName: 'Python编程与数据分析基础', chapter: '第4章 函数与模块', nodeIds: [12] },
  { entityType: 'question', entityId: '3', title: '循环结构填空题', courseName: 'Python编程与数据分析基础', chapter: '第3章 控制结构', nodeIds: [10, 11] },
]

const load = <T>(key: string, fallback: T): T => {
  try {
    const value = localStorage.getItem(key)
    return value ? JSON.parse(value) as T : fallback
  } catch {
    return fallback
  }
}

const courseIdsByName: Record<string, number> = {
  Python编程与数据分析基础: 1,
  软件工程经济学: 2,
  数据结构: 3,
}

export const knowledgeNodes = ref(load(nodeStorageKey, seedNodes).map((node) => ({
  ...node,
  courseId: courseIdsByName[node.courseName] ?? node.courseId,
})))
export const knowledgeAssociations = ref(load(associationStorageKey, seedAssociations))
export const confirmedKnowledgeNodes = computed(() => knowledgeNodes.value.filter((node) => node.status === 'CONFIRMED'))

const persist = () => {
  localStorage.setItem(nodeStorageKey, JSON.stringify(knowledgeNodes.value))
  localStorage.setItem(associationStorageKey, JSON.stringify(knowledgeAssociations.value))
}

export const listKnowledgeNodes = (courseName: string, chapter?: string) => confirmedKnowledgeNodes.value.filter((node) => {
  if (node.courseName !== courseName) return false
  if (!chapter || chapter.includes('全部') || chapter === '未关联章节') return true
  return node.chapter === chapter || node.chapter.includes(chapter) || chapter.includes(node.chapter)
})

export const knowledgeNames = (ids: number[]) => ids
  .map((id) => knowledgeNodes.value.find((node) => node.id === id)?.name)
  .filter((name): name is string => Boolean(name))

export const findKnowledgeIdsByNames = (courseName: string, names: string[]) => names
  .map((name) => knowledgeNodes.value.find((node) => node.courseName === courseName && node.name === name)?.id)
  .filter((id): id is number => id !== undefined)

export const addKnowledgeNode = (node: Omit<SharedKnowledgeNode, 'id'>) => {
  const duplicate = knowledgeNodes.value.find((item) => item.courseId === node.courseId && item.name.trim() === node.name.trim())
  if (duplicate) return duplicate
  const created = { ...node, id: Math.max(0, ...knowledgeNodes.value.map((item) => item.id)) + 1 }
  knowledgeNodes.value.push(created)
  persist()
  return created
}

export const setKnowledgeAssociation = (association: KnowledgeAssociation) => {
  const index = knowledgeAssociations.value.findIndex((item) => item.entityType === association.entityType && item.entityId === association.entityId)
  if (index >= 0) knowledgeAssociations.value[index] = { ...association, nodeIds: [...association.nodeIds] }
  else knowledgeAssociations.value.push({ ...association, nodeIds: [...association.nodeIds] })
  persist()
}

export const associationsForNode = (nodeId: number) => knowledgeAssociations.value.filter((item) => item.nodeIds.includes(nodeId))
