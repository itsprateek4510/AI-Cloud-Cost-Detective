import { useEffect, useRef, useState } from 'react';
import { api, downloadFile, money, type Account, type Portfolio, type Review } from '../api';
import { Icon } from '../components/Brand';
import { SpendHistory } from '../components/SpendHistory';
import { samplePortfolioForReviews, sampleSpend } from '../sample';
import { ExecutiveBrief } from '../components/ExecutiveBrief';

export function Overview({ token, accounts, demo, demoReviews = {}, onConnect, onScan, onFindings, onActions, onOpenScan }: {
  token: string; accounts: Account[]; scanId: number | null; demo: boolean;
  demoReviews?: Record<number, Review>;
  onConnect: () => void; onScan: () => void; onFindings: () => void; onActions?: () => void; onOpenScan?: (id: number) => void;
}) {
  const [livePortfolio, setPortfolio] = useState<Portfolio | null>(null);
  const portfolio = demo ? samplePortfolioForReviews(demoReviews) : livePortfolio;
  const [briefOpen, setBriefOpen] = useState(false);
  const [error, setError] = useState('');
  const [version, setVersion] = useState(0);
  const [downloading, setDownloading] = useState(false);
  const download = useRef<AbortController | null>(null);
  useEffect(() => () => download.current?.abort(), []);
  useEffect(() => {
    if (demo) return;
    const controller = new AbortController();
    setError('');
    api<Portfolio>('/portfolio', token, { signal: controller.signal }).then(data => {
      if (!controller.signal.aborted) setPortfolio(data);
    }).catch(error => { if (!controller.signal.aborted) setError(error.message); });
    return () => controller.abort();
  }, [token, demo, version]);

  async function brief() {
    const controller = new AbortController(); download.current = controller;
    setDownloading(true); setError('');
    try { await downloadFile('/portfolio/brief', 'cloudledger-executive-brief.txt', token, controller.signal); }
    catch (error) { if (!controller.signal.aborted) setError(error instanceof Error ? error.message : 'Unable to download brief'); }
    finally { if (!controller.signal.aborted) setDownloading(false); }
  }

  const verified = accounts.filter(a => a.verified_at && a.role_arn);
  return <div className="page-stack">
    <div className="page-heading"><div><p className="eyebrow">CLOUD COST INTELLIGENCE</p><h1>Your cloud, accounted for.</h1><p>One portfolio. Evidence-backed opportunities. A clear owner for the next step.</p></div>
      <div className="flex flex-wrap gap-3"><button onClick={demo ? onFindings : verified.length ? onScan : onConnect}>{demo ? 'Explore findings' : verified.length ? 'Start a scan' : 'Connect an integration'}<Icon name="arrow" /></button>
        {portfolio && <button className="secondary" onClick={() => setBriefOpen(true)}>Open executive brief</button>}
        {!demo && <button className="secondary" disabled={downloading} onClick={brief}>{downloading ? 'Preparing brief…' : 'Download executive brief'}</button>}</div>
    </div>
    {error && <p role="alert" className="error">{error}<button className="secondary" onClick={() => setVersion(v => v + 1)}>Retry overview</button></p>}
    {!portfolio && !error && <p role="status">Loading portfolio…</p>}
    {portfolio && <>
      {briefOpen && <ExecutiveBrief portfolio={portfolio} demo={demo} onClose={() => setBriefOpen(false)} />}
      <div className="metric-grid portfolio-metrics">
        <article className="metric-card"><span className="metric-label">Monthly opportunity · USD</span><strong>{money(portfolio.totals.savings_monthly)}</strong><span className="metric-note">Estimated · not realized savings</span><Icon name="report" /></article>
        <article className="metric-card"><span className="metric-label">Annualized opportunity</span><strong>{money(portfolio.totals.annualized_opportunity)}</strong><span className="metric-note">Monthly × 12 · unchanged assumptions</span><Icon name="grid" /></article>
        <article className="metric-card"><span className="metric-label">Current findings</span><strong>{portfolio.totals.findings_count}</strong><span className="metric-note">Latest completed scans only</span><Icon name="scan" /></article>
        <article className="metric-card"><span className="metric-label">AWS accounts assessed</span><strong>{portfolio.assessed_accounts}</strong><span className="metric-note">{portfolio.verified_connections} verified connections</span><Icon name="cloud" /></article>
      </div>
      <section className="panel"><div className="panel-heading"><div><h2>Review progress</h2><p>Open work: {money(portfolio.totals.actionable_monthly)} / month of estimated opportunity. Review states are self-reported, not verified AWS changes.</p></div><button className="text-button" onClick={onActions || onFindings}>Manage reviews <Icon name="arrow" /></button></div>
        <dl className="review-progress">{([
          ['open', 'Open'], ['in_progress', 'In progress'], ['resolved', 'Marked done'], ['dismissed', 'Accepted exception'],
        ] as const).map(([status, label]) => <div key={status}><dt>{label}</dt><dd aria-label={`${label} reviews`}>{portfolio.review_counts[status]}</dd></div>)}</dl>
      </section>
      {(portfolio.stale_accounts > 0 || portfolio.skipped_checks_count > 0 || portfolio.duplicate_connections > 0) && <section className="coverage-notice"><Icon name="shield" /><div><strong>Know the limits of your evidence.</strong><p>{portfolio.stale_accounts} accounts older than 7 days · {portfolio.skipped_checks_count} skipped checks · {portfolio.duplicate_connections} duplicate connections excluded from totals. A newer failed scan does not erase older results.</p></div></section>}
      <div className="overview-grid">
        <section className="panel"><div className="panel-heading"><div><h2>Where the opportunity sits</h2><p>Estimated monthly opportunity by resource type · USD</p></div><span className="badge neutral">{demo ? 'Fictional sample' : 'Saved scan evidence'}</span></div>
          {portfolio.by_service.length ? <div className="service-breakdown">{portfolio.by_service.map(service => <div key={service.service}>
            <div><strong>{service.service.toUpperCase()}</strong><span>{money(service.savings_monthly)}</span></div>
            <meter min={0} max={Math.max(Number(portfolio.totals.savings_monthly), 1)} value={Number(service.savings_monthly)} aria-label={`${service.service} opportunity`} />
            <small>{service.findings_count} findings</small>
          </div>)}</div> : <div className="empty-inline"><p>Connect AWS and run a scan to see resource-level opportunities.</p><button onClick={onConnect}>Connect AWS</button></div>}
        </section>
        <section className="insight-card"><span className="insight-icon"><Icon name="check" size={24} /></span><p className="eyebrow">TURN FINDINGS INTO FOLLOW-THROUGH</p><h2>From detection<br />to a decision.</h2><p>Capture an owner, record the context, and track reviews across scans. Changes to AWS remain in your hands.</p><ul><li><Icon name="check" />Prioritize by code-calculated savings</li><li><Icon name="check" />Keep resource-level review notes</li><li><Icon name="check" />Track work without claiming savings</li></ul><button className="light-button" onClick={onActions || onFindings}>Open action board <Icon name="arrow" /></button></section>
      </div>
      <section className="panel"><div className="panel-heading"><div><h2>Account coverage</h2><p>Read-only connections, scan freshness, and coverage gaps in one place.</p></div><button className="text-button" onClick={onConnect}>Manage integrations <Icon name="arrow" /></button></div>
        {portfolio.accounts.length ? <div className="overflow-x-auto" role="region" aria-label="Account coverage table" tabIndex={0}><table><thead><tr><th>Connection</th><th>Latest attempt</th><th>Evidence from</th><th>Coverage</th><th>Est. monthly opportunity</th><th>Action</th></tr></thead><tbody>
          {portfolio.accounts.map(account => <tr key={account.account_id}><td>AWS #{account.account_id}<p>{account.verified ? 'Verified' : 'Setup needed'}</p></td><td>{account.latest_status || 'Not scanned'}</td><td>{account.last_scanned_at ? new Date(account.last_scanned_at).toLocaleDateString() : '—'}{account.stale && <span className="badge medium">Stale</span>}</td>
            <td>{account.skipped_checks_count} skipped{account.verified && !account.included_in_totals && account.completed_scan_id && <p>Duplicate account · excluded</p>}</td><td>{account.included_in_totals ? money(account.savings_monthly) : '—'}</td><td>{account.completed_scan_id && <button className="secondary" onClick={() => onOpenScan ? onOpenScan(account.completed_scan_id!) : onFindings()}>View scan #{account.completed_scan_id}</button>}</td></tr>)}
        </tbody></table></div> : <p>Your first connection starts here. Connect AWS to begin.</p>}
      </section>
      <section className="panel" role="region" aria-label="Next best actions"><div className="panel-heading"><div><h2>Your next best actions</h2><p>Ordered by estimated monthly opportunity. Review dependencies before acting.</p></div><button className="text-button" onClick={onActions || onFindings}>Review actions <Icon name="arrow" /></button></div>
        {portfolio.top_opportunities.map(finding => <div className="action-row" key={finding.id}><span className={`status-dot ${finding.severity}`} /><div><strong>{finding.title}</strong><p>AWS #{finding.account_id} · {finding.resource_id} · {finding.review.owner || 'Unassigned'}</p></div><strong className="action-amount">{money(finding.savings_monthly)}<small> / month</small></strong></div>)}
        {!portfolio.top_opportunities.length && <p>No current actions. Check coverage and scan freshness before drawing conclusions.</p>}
      </section>
    </>}
    {demo ? <section className="panel spend-chart"><div className="panel-heading"><div><h2>Cloud spend</h2><p>USD · fictional sample · historical spend is separate from savings estimates.</p></div></div><div className="bar-chart" role="img" aria-label="Fictional monthly AWS spend">{sampleSpend.map(point => <div className="chart-column" key={point.month}><span>{money(String(point.amount))}</span><i style={{ height: `${point.amount / 8}px` }} /><small>{point.month}</small></div>)}</div></section>
      : verified.length > 0 && <section className="space-y-3"><p>Billing history for connection #{verified[0].id}; not a cross-account spend total.</p><SpendHistory key={verified[0].id} token={token} accountId={verified[0].id} /></section>}
  </div>;
}
