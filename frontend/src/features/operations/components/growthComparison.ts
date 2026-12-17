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

/** Growth in grams from the previous point of a curve, per point; null for the first point. */
export function growthSteps(curve: [number, number][]): (number | null)[] {
  return curve.map((point, i) => i === 0 ? null : Math.round((point[1] - curve[i - 1]![1]) * 100) / 100);
}

export type CurveMode = 'progress' | 'batchDays' | 'days';

/**
 * Weighing date (yyyy-mm-dd) of each point of the curve for the same inputs, in the same order, so
 * dates[i] labels curve[i]. Applies the same filters as the curve functions.
 */
export function curveDates(growth: BatchFishTypeGrowth | undefined, batch: BatchCycle | undefined, mode: CurveMode): string[] {
  const dates = [...new Set((growth?.points ?? []).map(p => p.date))].sort();
  if (mode === 'days') return dates;
  if (!batch?.stockingDate || !Number.isFinite(Date.parse(batch.stockingDate))) return [];
  if (mode === 'progress' && cycleDays(batch) === null) return [];
  const start = Date.parse(batch.stockingDate);
  return dates.filter(d => Math.round((Date.parse(d) - start) / 86_400_000) >= 0);
}

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

/** "02 Sep", or "02 Sep 26" when the labels span more than one year. Fixed names, so it does not vary by locale. */
export function formatSampleDate(iso: string, withYear: boolean): string {
  const [year = '', month = '1', day = ''] = iso.slice(0, 10).split('-');
  const label = `${day} ${MONTHS[Number(month) - 1] ?? ''}`;
  return withYear ? `${label} ${year.slice(2)}` : label;
}
