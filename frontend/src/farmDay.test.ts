import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { farmMonth, farmToday } from './farmDay';
import { daysUntil } from './features/batches/feedDates';

describe('the farm\'s day', () => {
  beforeEach(() => { vi.useFakeTimers(); });
  afterEach(() => { vi.useRealTimers(); });

  it('has begun in India while it is still yesterday in UTC', () => {
    vi.setSystemTime('2026-12-31T20:25:00Z'); // 1:55 on 1 January in India

    expect(farmToday()).toBe('2027-01-01');
    expect(farmMonth()).toBe('2027-01');
    expect(daysUntil('2027-01-02')).toBe(1);
  });

  it('changes at midnight in India', () => {
    vi.setSystemTime('2026-12-31T18:29:59Z');
    expect(farmToday()).toBe('2026-12-31');

    vi.setSystemTime('2026-12-31T18:30:00Z');
    expect(farmToday()).toBe('2027-01-01');
  });
});
