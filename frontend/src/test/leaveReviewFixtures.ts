import type { LeaveReviewContext } from '../types/leaveReview'
export const leaveReviewFixture: LeaveReviewContext = {
  asOf: '2026-11-04T05:00:00Z', accountingMode: 'BALANCE',
  team: { scope: 'Same department and office', members: 3, threshold: 1, days: [], explanation: 'Aggregate context' },
  holidays: { prefix: [], suffix: [], prefixTruncated: false, suffixTruncated: false, explanation: 'Calendar context' }, balances: [],
}
