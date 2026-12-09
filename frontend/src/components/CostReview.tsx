import type { CostReview as Review } from '../api';

function currency(value: string | null, unit: string | null) {
  return value === null ? '—' : Number(value).toLocaleString('en-US', { style: 'currency', currency: unit || 'USD' });
}

export function CostReview({ review }: { review: Review }) {
  const unavailable: Record<string, string> = {
    cost_unavailable: 'Billing history is unavailable. Check Cost Explorer activation and role permissions.',
    stale_cost_data: 'The cached billing data is stale. No confirmed alert was generated.',
    estimated_billing: 'AWS still marks this billing data as estimated. No confirmed alert was generated.',
    insufficient_data: 'Two completed billing months are required for this comparison.',
    invalid_cost_data: 'The billing response could not be validated. No alert was inferred.',
  };
  if (!review.available) return <p role="status" className="coverage-notice">{unavailable[review.reason || ''] || 'Cost review is unavailable.'} Unavailable does not mean zero spend.</p>;
  return <div className="space-y-5" aria-live="polite">
    <div className="metric-grid">
      <article className="metric-card"><span className="metric-label">{review.latest_month} · completed month</span><strong>{currency(review.latest_total, review.currency)}</strong><span className="metric-note">Unblended spend · {review.currency}</span></article>
      <article className="metric-card"><span className="metric-label">{review.previous_month} · previous month</span><strong>{currency(review.previous_total, review.currency)}</strong><span className="metric-note">Same-currency comparison</span></article>
      <article className="metric-card"><span className="metric-label">Month-over-month change</span><strong>{currency(review.change_amount, review.currency)}</strong><span className="metric-note">{review.change_percent === null ? 'Percentage undefined for zero/credit baseline' : `${review.change_percent}% change`}</span></article>
    </div>
    {review.budget_status === 'currency_mismatch' && <p className="coverage-notice">Your budget currency differs from billing currency. No conversion or budget alert was inferred.</p>}
    {review.alerts.map(alert => <section className="cost-alert" key={alert.code}><h3>{alert.title}</h3><p>{alert.detail}</p></section>)}
    {!review.alerts.length && <p>No thresholds exceeded in this completed-month comparison. This does not guarantee current-month spend.</p>}
    {review.drivers.length > 0 && <div><h3>Services contributing to the increase</h3><p className="mt-2">Individual increases can be offset by decreases elsewhere.</p><div className="overflow-x-auto" role="region" aria-label="Cost increase drivers" tabIndex={0}><table><thead><tr><th>Service</th><th>Increase · {review.currency}</th></tr></thead><tbody>{review.drivers.map(driver => <tr key={driver.service}><td>{driver.service}</td><td>{currency(driver.change_amount, review.currency)}</td></tr>)}</tbody></table></div></div>}
    <p className="text-sm">Historical billing is separate from resource-level savings estimates. These are threshold-based reviews, not real-time anomaly detection or a current-month forecast.</p>
  </div>;
}
