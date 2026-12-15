import type {BatchFishTypeGrowth} from '../api/sampleLogService';

export interface ComparisonSelection {
  batchId?: string;
  fishTypeId?: string;
}

/** Fish types stocked in a batch, as select items. Empty when the batch is unknown. */
export function fishTypeOptionsForBatch(
  batch: { fishSeeds?: { fishTypeId?: string }[] } | undefined,
  names: Record<string, string>,
): { id: string; name: string }[] {
  const ids = [...new Set((batch?.fishSeeds ?? []).map(s => s.fishTypeId).filter((id): id is string => !!id))];
  return ids.map(id => ({ id, name: names[id] ?? id }));
}

/** [days since the first weighing, weighted average g] per weighing, so two curves line up from day 0. */
export function growthCurve(growth: BatchFishTypeGrowth | undefined): [number, number][] {
  const points = [...(growth?.points ?? [])].sort((x, y) => x.date.localeCompare(y.date));
  const first = points[0];
  if (!first) return [];
  const start = Date.parse(first.date);
  return points.map(p => [
    Math.round((Date.parse(p.date) - start) / 86_400_000),
    Math.round(p.weightedAverage * 100) / 100,
  ]);
}
