import { useEffect, useState } from 'react';
import { api, money, type Opportunities, type Opportunity, type Review, type ReviewStatus } from '../api';
import { sampleOpportunities } from '../sample';

const statuses: { value: ReviewStatus; label: string }[] = [
  { value: 'open', label: 'Open' }, { value: 'in_progress', label: 'In progress' },
  { value: 'resolved', label: 'Marked done (self-reported)' }, { value: 'dismissed', label: 'Accepted exception' },
];

function ActionCard({ item, onSave, onOpenScan }: {
  item: Opportunity; onSave: (item: Opportunity, review: Review) => Promise<void>; onOpenScan: (id: number) => void;
}) {
  const [status, setStatus] = useState(item.review.status);
  const [owner, setOwner] = useState(item.review.owner);
  const [note, setNote] = useState(item.review.note);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  async function save() {
    setSaving(true); setError('');
    try { await onSave(item, { ...item.review, status, owner, note }); }
    catch (error) { setError(error instanceof Error ? error.message : 'Unable to save review'); }
    finally { setSaving(false); }
  }
  return <article className="panel action-card" aria-labelledby={`action-title-${item.id}`}>
    <div className="panel-heading"><div><span className={`badge ${item.severity}`}>{item.severity}</span><h2 id={`action-title-${item.id}`}>{item.title}</h2><p>AWS #{item.account_id} · {item.region} · <code>{item.resource_id}</code></p></div><strong className="action-amount">{money(item.savings_monthly)}<small>estimated / month</small></strong></div>
    <details className="finding-evidence"><summary>Review evidence and caveats</summary><p>{item.description}</p>{typeof item.details.pricing_note === 'string' && <p>{item.details.pricing_note}</p>}<button className="text-button" onClick={() => onOpenScan(item.scan_id)}>Open evidence · scan #{item.scan_id}</button></details>
    <form onSubmit={event => { event.preventDefault(); void save(); }} className="action-form">
      <label>Review status<select aria-label="Review status" value={status} onChange={event => setStatus(event.target.value as ReviewStatus)} disabled={saving}>{statuses.map(s => <option key={s.value} value={s.value}>{s.label}</option>)}</select></label>
      <label>Owner / team<input value={owner} maxLength={120} onChange={event => setOwner(event.target.value)} placeholder="e.g. Platform team" disabled={saving} /></label>
      <label className="action-notes">Review notes<textarea value={note} maxLength={2000} rows={2} onChange={event => setNote(event.target.value)} placeholder="Dependencies, decision, and next steps…" disabled={saving} /></label>
      <div className="action-save"><button disabled={saving}>{saving ? 'Saving…' : 'Save review'}</button><small>Saved for this resource across future scans.</small></div>
    </form>
    {(status === 'resolved' || status === 'dismissed') && <p className="review-caveat">This resource is still detected in the latest scan. Review state is self-reported, not verified remediation or realized savings.</p>}
    {error && <p role="alert" className="error">{error}</p>}
  </article>;
}

export function Actions({ token, demo = false, demoReviews = {}, onDemoReview, onOpenScan }: {
  token: string; demo?: boolean; demoReviews?: Record<number, Review>;
  onDemoReview?: (id: number, review: Review) => void; onOpenScan: (id: number) => void;
}) {
  const [data, setData] = useState<Opportunities | null>(null);
  const [status, setStatus] = useState('');
  const [severity, setSeverity] = useState('');
  const [search, setSearch] = useState('');
  const [appliedSearch, setAppliedSearch] = useState('');
  const [offset, setOffset] = useState(0);
  const [version, setVersion] = useState(0);
  const [loading, setLoading] = useState(!demo);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  useEffect(() => {
    if (demo) return;
    const controller = new AbortController();
    setLoading(true); setError('');
    const query = new URLSearchParams({ limit: '20', offset: String(offset), search: appliedSearch });
    if (status) query.set('status', status);
    if (severity) query.set('severity', severity);
    api<Opportunities>(`/opportunities?${query}`, token, { signal: controller.signal }).then(result => {
      if (!controller.signal.aborted) setData(result);
    }).catch(error => { if (!controller.signal.aborted) setError(error.message); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [token, demo, status, severity, appliedSearch, offset, version]);

  const demoItems = sampleOpportunities.map(item => ({ ...item, review: demoReviews[item.id] || item.review }))
    .filter(item => (!status || item.review.status === status) && (!severity || item.severity === severity)
      && `${item.title} ${item.resource_id} ${item.review.owner}`.toLowerCase().includes(appliedSearch.toLowerCase()));
  const items = demo ? demoItems : data?.items || [];
  const total = demo ? demoItems.length : data?.total || 0;
  async function save(item: Opportunity, review: Review) {
    setNotice('');
    if (demo) onDemoReview?.(item.id, { ...review, revision: review.revision + 1 });
    else {
      await api<Review>(`/findings/${item.id}/review`, token, { method: 'PUT', body: JSON.stringify({
        status: review.status, owner: review.owner, note: review.note, expected_revision: item.review.revision,
      }) });
      setVersion(v => v + 1);
    }
    setNotice(demo ? 'Review saved in this demo session only. No live data changed.' : 'Review saved. This does not modify AWS resources.');
  }

  return <div className="page-stack">
    <div className="page-heading"><div><p className="eyebrow">FROM EVIDENCE TO OWNERSHIP</p><h1>Make the next move clear.</h1><p>Prioritize current opportunities, assign a team label, and keep the decision context.</p></div><span className="badge neutral">{demo ? 'Fictional demo' : 'Latest completed scans'}</span></div>
    <section className="panel"><form className="action-filters" onSubmit={event => { event.preventDefault(); setAppliedSearch(search.trim()); setOffset(0); }}>
      <label>Filter by status<select value={status} onChange={event => { setStatus(event.target.value); setOffset(0); }}><option value="">All review states</option>{statuses.map(s => <option key={s.value} value={s.value}>{s.label}</option>)}</select></label>
      <label>Filter by severity<select value={severity} onChange={event => { setSeverity(event.target.value); setOffset(0); }}><option value="">All severities</option>{['high', 'medium', 'low'].map(s => <option key={s}>{s}</option>)}</select></label>
      <label>Search actions<input type="search" value={search} maxLength={200} onChange={event => setSearch(event.target.value)} placeholder="Resource, finding, or owner" /></label><button className="secondary">Search</button>
      {!demo && <button className="secondary" type="button" onClick={() => setVersion(v => v + 1)}>Refresh actions</button>}
    </form><p className="mt-4">{total} matching opportunities · ordered by estimated savings. Owner labels do not grant access or send notifications.</p></section>
    {loading && <p role="status">Loading actions…</p>}
    {error && <p role="alert" className="error">{error}</p>}
    {notice && <p role="status" className="success">{notice}</p>}
    {!loading && !error && items.map(item => <ActionCard key={`${item.id}:${item.review.revision}`} item={item} onSave={save} onOpenScan={onOpenScan} />)}
    {!loading && !error && !items.length && <section className="panel empty-state"><h2>No actions match.</h2><p>Try different filters, or run a scan after connecting AWS. A clean list is not proof of complete coverage.</p></section>}
    {!demo && data && <div className="flex flex-wrap items-center gap-4"><button className="secondary" disabled={loading || offset === 0} onClick={() => setOffset(Math.max(0, offset - 20))}>Previous actions</button><span>Page {Math.floor(offset / 20) + 1}</span><button className="secondary" disabled={loading || offset + 20 >= total} onClick={() => setOffset(offset + 20)}>Next actions</button></div>}
  </div>;
}
