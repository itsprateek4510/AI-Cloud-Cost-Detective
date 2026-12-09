import type { Opportunity, Portfolio, Review, Scan } from './api';

// Explicitly fictional, isolated from all authenticated API state.
export const sampleScan: Scan = {
  scan_id: 1, account_id: 1, status: 'completed', progress: 100,
  totals: { findings_count: 3, savings_monthly: '93.99' },
  skipped_checks: [], error_message: null,
  created_at: '2026-09-30T10:00:00Z', completed_at: '2026-09-30T10:02:00Z',
  findings: [
    { id: 1, rule_id: 'ebs_unattached', resource_id: 'vol-sample-01', resource_type: 'ebs', region: 'us-east-1', severity: 'low', title: 'An unattached volume is still costing you.', description: 'This 600 GiB gp3 volume is not attached to an instance. Check ownership and backup requirements before removal.', savings_monthly: '48.00', details: { pricing_note: 'Illustration: 600 GiB × $0.08/GiB-month. Verify your applicable rate.' } },
    { id: 2, rule_id: 'ec2_idle', resource_id: 'i-sample-02', resource_type: 'ec2', region: 'us-east-1', severity: 'medium', title: 'Low utilization across 14 complete days.', description: 'A sample t3.medium instance has consistently low CPU and network activity. Confirm workload dependencies before stopping it.', savings_monthly: '42.34', details: { pricing_note: 'Illustrative rate, not live AWS pricing. Low utilization is a review signal.' } },
    { id: 3, rule_id: 'eip_unused', resource_id: 'eipalloc-sample-03', resource_type: 'eip', region: 'us-east-1', severity: 'low', title: 'An Elastic IP has no associated resource.', description: 'This address is unassociated. Check DNS and allowlists before releasing it.', savings_monthly: '3.65', details: { pricing_note: 'Illustration: $0.005/hour × 730 hours.' } },
  ],
};

export const sampleSpend = [
  { month: 'Apr', amount: 642 }, { month: 'May', amount: 714 },
  { month: 'Jun', amount: 685 }, { month: 'Jul', amount: 762 },
  { month: 'Aug', amount: 708 }, { month: 'Sep', amount: 584 },
];

export const sampleOpportunities: Opportunity[] = sampleScan.findings.map(finding => ({
  ...finding, account_id: 1, scan_id: 1,
  review: { status: 'open', owner: '', note: '', revision: 0, updated_at: null },
}));

export const samplePortfolio: Portfolio = {
  generated_at: '2026-09-30T10:02:00Z', connection_count: 1, verified_connections: 1, assessed_accounts: 1,
  duplicate_connections: 0, stale_accounts: 0, skipped_checks_count: 0,
  totals: { findings_count: 3, savings_monthly: '93.99', annualized_opportunity: '1127.88', actionable_monthly: '93.99' },
  review_counts: { open: 3, in_progress: 0, resolved: 0, dismissed: 0 },
  by_service: sampleScan.findings.map(f => ({ service: f.resource_type, findings_count: 1, savings_monthly: f.savings_monthly })),
  accounts: [{ account_id: 1, verified: true, included_in_totals: true, latest_scan_id: 1, latest_status: 'completed',
    completed_scan_id: 1, last_scanned_at: sampleScan.completed_at, stale: false, findings_count: 3,
    savings_monthly: '93.99', skipped_checks_count: 0 }],
  top_opportunities: sampleOpportunities,
};

export function samplePortfolioForReviews(reviews: Record<number, Review>): Portfolio {
  const items = sampleOpportunities.map(item => ({ ...item, review: reviews[item.id] || item.review }));
  const counts = { open: 0, in_progress: 0, resolved: 0, dismissed: 0 };
  for (const item of items) counts[item.review.status] += 1;
  const actionable = items.filter(item => ['open', 'in_progress'].includes(item.review.status));
  // Fictional demo arithmetic only; live money is always calculated with Decimal on the backend.
  const cents = actionable.reduce((sum, item) => sum + Math.round(Number(item.savings_monthly) * 100), 0);
  return { ...samplePortfolio, review_counts: counts, top_opportunities: actionable,
    totals: { ...samplePortfolio.totals, actionable_monthly: (cents / 100).toFixed(2) } };
}
