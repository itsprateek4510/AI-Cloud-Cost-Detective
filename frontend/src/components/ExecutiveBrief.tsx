import { money, type Portfolio } from '../api';

export function ExecutiveBrief({ portfolio, demo, onClose }: { portfolio: Portfolio; demo: boolean; onClose: () => void }) {
  return <section className="panel executive-brief" role="region" aria-labelledby="executive-brief-title">
    <div className="panel-heading"><div><p className="eyebrow">CLOUDLEDGER · EXECUTIVE BRIEF</p><h2 id="executive-brief-title">Executive cost review</h2>
      <p>{demo ? 'Fictional sample · not customer results' : 'Private portfolio snapshot'} · {new Date(portfolio.generated_at).toLocaleDateString()}</p></div>
      <div className="flex flex-wrap gap-3 no-print"><button onClick={() => window.print()}>Print / save PDF</button><button className="secondary" onClick={onClose}>Close brief</button></div>
    </div>
    <div className="brief-metrics"><div><span>Monthly opportunity · USD</span><strong>{money(portfolio.totals.savings_monthly)}</strong></div><div><span>Annualized opportunity · USD</span><strong>{money(portfolio.totals.annualized_opportunity)}</strong></div><div><span>Accounts assessed</span><strong>{portfolio.assessed_accounts}</strong></div></div>
    <h3>The evidence</h3><p>{portfolio.totals.findings_count} findings from the latest completed scan per assessed AWS account. {portfolio.duplicate_connections} duplicate connections excluded. {portfolio.stale_accounts} accounts have evidence older than seven days; {portfolio.skipped_checks_count} checks were skipped.</p>
    <h3>Review progress · self-reported</h3><p>{portfolio.review_counts.open} open · {portfolio.review_counts.in_progress} in progress · {portfolio.review_counts.resolved} marked done · {portfolio.review_counts.dismissed} accepted exceptions. Open work represents {money(portfolio.totals.actionable_monthly)} per month of estimated opportunity.</p>
    <h3>Highest-priority open work</h3>
    {portfolio.top_opportunities.length ? <ol>{portfolio.top_opportunities.map(item => <li key={item.id}><strong>{item.title}</strong><p>AWS #{item.account_id} · {item.region} · {item.review.owner || 'Unassigned'} · {money(item.savings_monthly)} / month</p></li>)}</ol> : <p>No open work in this snapshot. Check scan freshness and permissions before concluding there is no waste.</p>}
    <h3>Assumptions and boundaries</h3><p>These are estimates, not realized savings or AWS billing quotes. Annualization is monthly opportunity × 12 with unchanged prices and resources; opportunities may overlap. Workflow status does not verify remediation. No AWS resources were modified.</p>
    <p className="brief-footer">Read-only AWS access · deterministic detection and savings arithmetic · optional AI explanations</p>
  </section>;
}
