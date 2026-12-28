import { describe, expect, it } from 'vitest'
import { groupChapters, neighbors, nodeHeight, nodeLayout, nodeWidth, validateRelation } from '../src/components/teacher/knowledge/graph'
import type { KnowledgeEdgeRecord, KnowledgeNodeRecord } from '../src/api/knowledge'
import type { CourseChapter } from '../src/api/courses'

const nodes: KnowledgeNodeRecord[] = Array.from({ length: 12 }, (_, k) => ({
  id: k + 1, courseId: 41, catalogNodeId: k === 0 ? 23 : 26, nodeName: '知识点' + k, status: 'CONFIRMED', level: 1,
}))
const link = (id: number, from: number, to: number, type = 'PREREQUISITE'): KnowledgeEdgeRecord => ({
  id, sourceNodeId: from, targetNodeId: to, relationType: type,
})
const links = [
  link(1, 1, 2), link(2, 2, 3), link(3, 3, 4), link(4, 4, 5),
  link(5, 2, 6, 'CONTAINS'), link(6, 7, 2, 'RELATED'), link(7, 8, 2, 'CONTAINS'),
]

describe('teacher graph layout', () => {
  it('counts section membership once even with identical chapter titles', () => {
    const catalog = [ { id: 21, title: '基础', parentId: null }, { id: 23, title: '变量', parentId: 21 },
      { id: 26, title: '基础', parentId: null } ] as CourseChapter[]
    expect(groupChapters(catalog, nodes).map(group => group.count)).toEqual([1, 11])
  })

  it('preserves every node without overlap across long chains, isolated nodes, mixed relation cycles and empty filters', () => {
    for (const edges of [links, [], [...links, link(99, 4, 1, 'CONTAINS')], nodes.slice(1).map(n => link(n.id, n.id - 1, n.id))]) {
      const layout = nodeLayout(nodes, edges)
      expect(layout.points).toHaveLength(nodes.length)
      expect(layout.paths).toHaveLength(edges.length)
      expect(layout).toEqual(nodeLayout(nodes, edges))
      for (const a of layout.points) {
        for (const b of layout.points) {
          if (a !== b) expect(Math.abs(a.x - b.x) >= nodeWidth || Math.abs(a.y - b.y) >= nodeHeight).toBe(true)
        }
      }
    }
  })

  it('retains direction and includes only immediate neighbors in focus mode', () => {
    expect(neighbors(2, links)).toEqual({ parent: [8], children: [6], before: [1], after: [3], related: [7] })
    const focus = nodeLayout(nodes, links, nodes[1])
    expect(focus.paths).toHaveLength(5)
    expect(focus.points).toHaveLength(6)
    const x = (id: number) => focus.points.find(p => p.node.id === id)?.x
    expect(x(1)).toBeLessThan(x(2)!)
    expect(x(3)).toBeGreaterThan(x(2)!)
    expect(x(4)).toBeUndefined()
    expect(nodeLayout(nodes, [], nodes[1]).points).toHaveLength(1)
  })

  it('uses distinct arrow ports for converging prerequisites and bounds wide chapters', () => {
    const incoming = [link(10, 1, 5), link(11, 2, 5), link(12, 3, 5)]
    const focus = nodeLayout(nodes, incoming, nodes[4])
    expect(new Set(focus.paths.map(p => p.path.split(' ').at(-1))).size).toBe(3)
    const wide = [...nodes, ...nodes.slice(0, 6).map(n => ({ ...n, id: n.id + 100 }))]
    expect(nodeLayout(wide, []).width).toBeLessThanOrEqual(900)
  })

  it('rejects self links, both types of cycle, multiple parents and reverse related duplicates', () => {
    expect(validateRelation(links, 'PREREQUISITE', 2, 2)).toContain('自身')
    expect(validateRelation(links, 'PREREQUISITE', 1, 2)).toContain('已存在')
    expect(validateRelation(links, 'PREREQUISITE', 5, 1)).toContain('循环')
    expect(validateRelation(links, 'CONTAINS', 6, 8)).toContain('循环')
    expect(validateRelation(links, 'CONTAINS', 4, 2)).toContain('父知识点')
    expect(validateRelation(links, 'RELATED', 2, 7)).toContain('已存在')
    expect(validateRelation(links, 'RELATED', 1, 3)).toBe('')
  })
})
