import { ref, watch, type Ref } from 'vue'

import type { PayMonthLine } from '@/api/types'

/**
 * What is typed for each worker of a month. Fields nobody touched follow the service's figures, so that a salary
 * corrected meanwhile is not paid at its old amount; fields someone changed stay.
 *
 * @param make    a worker's fields before anyone types
 * @param entered fields that are already entered, by worker
 */
export function useWorkerRows<Row extends Record<string, string | boolean>>(
  lines: () => PayMonthLine[] | undefined, make: (line: PayMonthLine) => Row, entered: Record<string, Row>,
) {
  const rows = ref(entered) as Ref<Record<string, Row>>
  const made: Record<string, Row> = {}

  watch(lines, (found) => {
    for (const line of found ?? []) {
      const id = line.employeeId
      const now = rows.value[id]
      const before = made[id]
      if (now && !before) {
        continue
      }
      const fresh = make(line)
      rows.value[id] = now && before
        ? Object.fromEntries(Object.entries(fresh).map(([field, value]) =>
          [field, now[field] === before[field] ? value : now[field]])) as Row
        : { ...fresh }
      made[id] = fresh
    }
  }, { immediate: true })

  return rows
}
