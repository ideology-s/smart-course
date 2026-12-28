import { useTemplateRef, watch, type WatchSource } from 'vue'
import type { TableInstance } from 'element-plus'

/** Return to the first row after paging or applying a new filter, without clearing selection. */
export function useListTable(...sources: WatchSource[]) {
  const table = useTemplateRef<TableInstance>('listTable')
  watch(sources, () => table.value?.setScrollTop(0), { flush: 'post' })
  return table
}
