import { describe, expect, it } from 'vitest'
import { isSupersededMigrationOpening } from './ElLedgerModal'
import type { LeaveLedgerEntryResponse } from '../../types/api'

function entry(id: number, source: LeaveLedgerEntryResponse['source'], entryDate = '2026-10-01', deltaDays = 311): LeaveLedgerEntryResponse {
  return {
    id, employeeId: 111, employeeCode: '2808', leaveTypeId: 1, leaveTypeCode: 'EL', entryDate, deltaDays, source,
    description: '', relatedDailyAttendanceId: null, relatedLeaveApplicationId: null, createdAt: '2026-10-01T00:00:00Z',
  }
}

describe('EL ledger opening entries', () => {
  it('excludes only a legacy migration opening that duplicates the same certified baseline', () => {
    const baseline = entry(1, 'BASELINE_TAKEON')
    const duplicateMigration = entry(2, 'MIGRATION_OPENING_BALANCE')
    const entries = [baseline, duplicateMigration]

    expect(isSupersededMigrationOpening(baseline, entries)).toBe(false)
    expect(isSupersededMigrationOpening(duplicateMigration, entries)).toBe(true)
  })

  it('retains a migration opening when it is not the same baseline credit', () => {
    const baseline = entry(1, 'BASELINE_TAKEON')
    const distinctMigration = entry(2, 'MIGRATION_OPENING_BALANCE', '2026-10-02')

    expect(isSupersededMigrationOpening(distinctMigration, [baseline, distinctMigration])).toBe(false)
  })
})
