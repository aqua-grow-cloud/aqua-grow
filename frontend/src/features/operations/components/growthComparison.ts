import type {BatchFishTypeGrowth} from '../api/sampleLogService';

export interface ComparisonSelection {
  batchId?: string;
  fishTypeId?: string;
  /** Weighing dates (yyyy-mm-dd) bounding the growth medal; default to the first and latest weighing. */
  fromDate?: string;
  toDate?: string;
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

export interface BatchCycle {
  stockingDate?: string;
  estimatedHarvestDate?: string;
}

/** Planned cycle length in whole days (stocking to estimated harvest), null when unknown or not positive. */
export function cycleDays(batch: BatchCycle | undefined): number | null {
  if (!batch?.stockingDate || !batch.estimatedHarvestDate) return null;
  const days = Math.round((Date.parse(batch.estimatedHarvestDate) - Date.parse(batch.stockingDate)) / 86_400_000);
  return Number.isFinite(days) && days > 0 ? days : null;
}

/**
 * [relative sampling progress %, weighted average g] per weighing, where
 * progress = days since batch start / total cycle days x 100, so batches with different cycle lengths line up
 * at the same stage. Empty when the cycle length is unknown. Weighings before stocking are dropped.
 */
export function cycleProgressCurve(growth: BatchFishTypeGrowth | undefined, batch: BatchCycle | undefined): [number, number][] {
  const total = cycleDays(batch);
  if (total === null || !batch?.stockingDate) return [];
  const start = Date.parse(batch.stockingDate);
  const points = [...(growth?.points ?? [])].sort((x, y) => x.date.localeCompare(y.date));
  return points
    .map(p => ({ days: Math.round((Date.parse(p.date) - start) / 86_400_000), w: p.weightedAverage }))
    .filter(p => p.days >= 0)
    .map(p => [Math.round((p.days / total) * 1000) / 10, Math.round(p.w * 100) / 100] as [number, number]);
}

/**
 * [days since the batch's stocking date, weighted average g] per weighing, so batches stocked on different dates
 * share an x axis. Empty without a stocking date. Weighings before stocking are dropped.
 */
export function batchDaysCurve(growth: BatchFishTypeGrowth | undefined, batch: BatchCycle | undefined): [number, number][] {
  if (!batch?.stockingDate) return [];
  const start = Date.parse(batch.stockingDate);
  if (!Number.isFinite(start)) return [];
  const points = [...(growth?.points ?? [])].sort((x, y) => x.date.localeCompare(y.date));
  return points
    .map(p => [Math.round((Date.parse(p.date) - start) / 86_400_000), Math.round(p.weightedAverage * 100) / 100] as [number, number])
    .filter(([days]) => days >= 0);
}

/** Distinct weighing dates, oldest first. */
export function weighingDates(growth: BatchFishTypeGrowth | undefined): string[] {
  return [...new Set((growth?.points ?? []).map(p => p.date))].sort();
}

export interface GrowthBetween {
  grams: number;
  percent: number | null;
  days: number;
  gramsPerDay: number | null;
}

/**
 * Growth of the weighted average weight from one weighing to another. Null when either date has no weighing.
 * Dates may be given in either order; the earlier one is the start. Percent is null from a zero weight and
 * g/day is null when both weighings fall on the same day.
 */
export function growthBetween(growth: BatchFishTypeGrowth | undefined, from: string | undefined, to: string | undefined): GrowthBetween | null {
  const points = growth?.points ?? [];
  const a = points.find(p => p.date === from);
  const b = points.find(p => p.date === to);
  if (!a || !b) return null;
  const [start, end] = a.date <= b.date ? [a, b] : [b, a];
  const days = Math.round((Date.parse(end.date) - Date.parse(start.date)) / 86_400_000);
  const grams = end.weightedAverage - start.weightedAverage;
  return {
    grams,
    percent: start.weightedAverage > 0 ? (grams / start.weightedAverage) * 100 : null,
    days,
    gramsPerDay: days > 0 ? grams / days : null,
  };
}
