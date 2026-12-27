import { useQuery } from '@tanstack/vue-query'

import type { Todo } from '@/api/types'
import { ALL, get } from '../../expenses/api/expensesApi'

/** What the farm still has to do; a branch gets only its leases. */
export function useTodos() {
  return useQuery({ queryKey: [...ALL, 'to-do'], queryFn: () => get<Todo[]>('/api/to-do') })
}
