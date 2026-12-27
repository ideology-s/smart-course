import { beforeEach, describe, expect, it, vi } from 'vitest'

const nodeStorageKey = 'smart-course-knowledge-nodes-v1'
const associationStorageKey = 'smart-course-knowledge-associations-v1'

async function loadHub() {
  vi.resetModules()
  return import('../src/stores/knowledgeHub')
}

describe('knowledgeHub store helpers', () => {
  beforeEach(() => {
    localStorage.clear()
  })

  it('loads fallback seed data and filters knowledge nodes', async () => {
    localStorage.setItem(nodeStorageKey, '{bad-json')
    const hub = await loadHub()
    const first = hub.knowledgeNodes.value[0]

    expect(hub.confirmedKnowledgeNodes.value.length).toBeGreaterThan(0)
    expect(hub.listKnowledgeNodes(first.courseName)).toContain(first)
    expect(hub.listKnowledgeNodes(first.courseName, first.chapter)).toContain(first)
    expect(hub.listKnowledgeNodes('missing-course')).toEqual([])
    expect(hub.knowledgeNames([first.id, -1])).toEqual([first.name])
    expect(hub.findKnowledgeIdsByNames(first.courseName, [first.name, 'missing'])).toEqual([first.id])
  })

  it('deduplicates new nodes and persists associations', async () => {
    const hub = await loadHub()
    const first = hub.knowledgeNodes.value[0]

    const duplicate = hub.addKnowledgeNode({
      courseId: first.courseId,
      courseName: first.courseName,
      catalogNodeId: first.catalogNodeId,
      chapter: first.chapter,
      name: ` ${first.name} `,
      code: first.code,
      description: first.description,
      difficulty: first.difficulty,
      parentId: first.parentId,
      sourceType: 'MANUAL',
      status: 'CONFIRMED',
    })
    expect(duplicate.id).toBe(first.id)

    const created = hub.addKnowledgeNode({
      courseId: first.courseId,
      courseName: first.courseName,
      chapter: first.chapter,
      name: 'Unique node',
      code: 'UNIQUE-1',
      description: 'description',
      difficulty: first.difficulty,
      sourceType: 'MANUAL',
      status: 'CONFIRMED',
    })
    expect(created.id).toBeGreaterThan(first.id)
    expect(localStorage.getItem(nodeStorageKey)).toContain('Unique node')

    hub.setKnowledgeAssociation({
      entityType: 'resource',
      entityId: 'unique',
      title: 'Resource',
      courseName: first.courseName,
      chapter: first.chapter,
      nodeIds: [created.id],
    })
    expect(hub.associationsForNode(created.id)).toHaveLength(1)
    expect(localStorage.getItem(associationStorageKey)).toContain('unique')

    hub.setKnowledgeAssociation({
      entityType: 'resource',
      entityId: 'unique',
      title: 'Resource updated',
      courseName: first.courseName,
      chapter: first.chapter,
      nodeIds: [first.id, created.id],
    })
    expect(hub.associationsForNode(first.id).some((item) => item.entityId === 'unique')).toBe(true)
  })
})
