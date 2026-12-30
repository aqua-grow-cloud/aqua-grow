import { computed, ref } from 'vue'

import { errorMessage } from '@/api/client'
import { useBatches } from '@/api/farm'
import { useEntries } from '../expenses/api/expensesApi'
import { useSaleEntries } from '../income/api/salesApi'

/**
 * Every sale, every expense up to today and the farm's batches, for what compares them. They are given only together:
 * a total with one of them missing would be wrong.
 */
export function useMoneySources() {
  const sales = useSaleEntries(ref({}))
  const expenses = useEntries(ref({}))
  const batches = useBatches()
  const queries = [sales, expenses, batches]

  const error = computed(() => {
    const failed = [sales, expenses].find((query) => query.error.value)
    if (failed) {
      return errorMessage(failed.error.value)
    }
    return batches.error.value ? 'Batches could not be loaded' : null
  })
  const money = computed(() =>
    error.value === null && sales.data.value && expenses.data.value && batches.data.value
      ? { sales: sales.data.value, expenses: expenses.data.value, batches: batches.data.value }
      : undefined)
  const retry = () => queries.filter((query) => query.isError.value).forEach((query) => query.refetch())

  return { sales, money, error, retry }
}
