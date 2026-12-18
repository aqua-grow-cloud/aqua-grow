import {FishStockEventType, type FishStockEvent} from '@/api/manual/types';

export interface FeedRecord {
  date?: string;
  feedType?: string;
  amount?: number;
}

export interface MonthlyFeedTotals {
  byType: Record<string, number>;
  total: number;
  feedings: number;
}

export interface MonthlyFeedRow extends MonthlyFeedTotals {
  key: string;
  month: string;
  harvested: string[];
}

export interface MonthlyFeed {
  feedTypes: string[];
  rows: MonthlyFeedRow[];
  totals: MonthlyFeedTotals;
}

const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October',
  'November', 'December'];

const round = (value: number) => Math.round(value * 100) / 100;

function add(target: MonthlyFeedTotals, type: string, kg: number) {
  target.byType[type] = round((target.byType[type] ?? 0) + kg);
  target.total = round(target.total + kg);
  target.feedings += 1;
}

/**
 * One batch's feed pivoted month by feed type, oldest month first, with the fish types harvested in each month.
 * A month with a harvest but no feeding still gets a row, so its note is not lost.
 */
export function buildMonthlyFeed(
  logs: FeedRecord[], events: FishStockEvent[], fishTypeNames: Record<string, string>,
): MonthlyFeed {
  const rows = new Map<string, MonthlyFeedRow>();
  const totals: MonthlyFeedTotals = { byType: {}, total: 0, feedings: 0 };
  const types = new Set<string>();

  const rowFor = (date: string) => {
    const key = date.slice(0, 7);
    let row = rows.get(key);
    if (!row) {
      const [year, month] = key.split('-');
      row = { key, month: `${MONTHS[Number(month) - 1]} ${year}`, harvested: [], byType: {}, total: 0, feedings: 0 };
      rows.set(key, row);
    }
    return row;
  };

  for (const log of logs) {
    if (!log.date) continue;
    const type = log.feedType || 'Unspecified';
    types.add(type);
    add(rowFor(log.date), type, log.amount ?? 0);
    add(totals, type, log.amount ?? 0);
  }
  // Without any feeding there is nothing to explain, so harvests alone do not make a table
  if (totals.feedings > 0) {
    for (const event of events) {
      if (event.type !== FishStockEventType.HARVEST) continue;
      const name = fishTypeNames[event.fishTypeId ?? ''] ?? 'Fish';
      const row = rowFor(event.date);
      if (!row.harvested.includes(name)) row.harvested.push(name);
    }
  }

  return {
    feedTypes: [...types].sort(),
    rows: [...rows.values()].sort((a, b) => a.key.localeCompare(b.key)),
    totals,
  };
}
