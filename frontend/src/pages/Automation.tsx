import { useEffect, useRef, useState } from 'react';
import { api, type Account, type AutomationPreferences, type CostReview as Review, type ScheduleHistory } from '../api';
import { CostReview } from '../components/CostReview';

interface Props { token: string; accounts: Account[]; onOpenScan: (id: number) => void; demo?: boolean; onConnect?: () => void; onSignIn?: () => void }
const days = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday'];

function values(preferences: AutomationPreferences) {
  const { enabled, cadence, weekday, hour_utc, email_reports, budget_monthly, budget_currency, change_percent, minimum_change } = preferences;
  return { enabled, cadence, weekday, hour_utc, email_reports, budget_monthly, budget_currency, change_percent, minimum_change };
}

function AutomationPreview({ onSignIn }: { onSignIn?: () => void }) {
  return <div className="page-stack"><div className="page-heading"><div><p className="eyebrow">A REVIEW THAT KEEPS RUNNING</p><h1>Stay ahead of cloud waste.</h1><p>Fictional preview · no schedules, emails, or AWS calls are enabled.</p></div>{onSignIn && <button onClick={onSignIn}>Sign in to configure automation</button>}</div>
    <section className="panel"><h2>Set it once. Keep reviewing.</h2><div className="getting-started"><div className="setup-card"><strong>Scheduled AWS scans</strong><p>Choose daily or weekly checks at a UTC hour. Pause whenever you need.</p></div><div className="setup-card"><strong>Opt-in owner reports</strong><p>Send scan summaries only to your verified Google email, when the operator has configured SMTP.</p></div><div className="setup-card"><strong>Completed-month cost reviews</strong><p>Review budgets, month-over-month changes, and the services behind an increase.</p></div></div></section>
    <section className="panel space-y-4"><h2>Example budget review · fictional data</h2><CostReview review={{ available: true, reason: null, currency: 'USD', latest_month: '2026-09', previous_month: '2026-08', latest_total: '584.00', previous_total: '708.00', change_amount: '-124.00', change_percent: '-17.51', budget_status: 'exceeded', budget_monthly: '500.00', alerts: [{ code: 'budget_exceeded', title: 'Completed month exceeded your budget', detail: 'Fictional September spend of USD 584.00 exceeded a USD 500.00 budget. This is not a current-month forecast.' }], drivers: [] }} /></section>
  </div>;
}

export function Automation(props: Props) {
  return props.demo ? <AutomationPreview onSignIn={props.onSignIn} /> : <LiveAutomation {...props} />;
}

function LiveAutomation({ token, accounts, onOpenScan, onConnect }: Props) {
  const [selected, setSelected] = useState('');
  const accountId = accounts.some(a => String(a.id) === selected) ? Number(selected) : (accounts.find(a => a.verified_at && a.role_arn) || accounts[0])?.id;
  const account = accounts.find(a => a.id === accountId);
  const verified = !!(account?.verified_at && account.role_arn);
  const [draft, setDraft] = useState<AutomationPreferences | null>(null);
  const [saved, setSaved] = useState<AutomationPreferences | null>(null);
  const [history, setHistory] = useState<ScheduleHistory | null>(null);
  const [review, setReview] = useState<Review | null>(null);
  const [offset, setOffset] = useState(0);
  const [reload, setReload] = useState(0);
  const [historyVersion, setHistoryVersion] = useState(0);
  const [saving, setSaving] = useState(false);
  const [reviewing, setReviewing] = useState(false);
  const [error, setError] = useState('');
  const [historyError, setHistoryError] = useState('');
  const [notice, setNotice] = useState('');
  const request = useRef<AbortController | null>(null);
  const saveRequest = useRef<AbortController | null>(null);
  useEffect(() => {
    const controller = new AbortController();
    request.current?.abort(); saveRequest.current?.abort();
    setDraft(null); setSaved(null); setReview(null); setError(''); setNotice(''); setSaving(false); setReviewing(false);
    if (accountId) api<AutomationPreferences>(`/accounts/${accountId}/automation`, token, { signal: controller.signal })
      .then(data => { if (!controller.signal.aborted) { setDraft(data); setSaved(data); } })
      .catch(error => { if (!controller.signal.aborted) setError(error.message); });
    return () => { controller.abort(); request.current?.abort(); saveRequest.current?.abort(); };
  }, [token, accountId, reload]);
  useEffect(() => {
    const controller = new AbortController();
    setHistory(null); setHistoryError('');
    if (accountId) api<ScheduleHistory>(`/accounts/${accountId}/schedule-runs?limit=20&offset=${offset}`, token, { signal: controller.signal })
      .then(data => { if (!controller.signal.aborted) setHistory(data); })
      .catch(error => { if (!controller.signal.aborted) setHistoryError(error.message); });
    return () => controller.abort();
  }, [token, accountId, offset, historyVersion, reload]);
  const dirty = !!(draft && saved && JSON.stringify(values(draft)) !== JSON.stringify(values(saved)));

  async function save() {
    if (!draft) return;
    const controller = new AbortController(); saveRequest.current = controller;
    setSaving(true); setError(''); setNotice('');
    try {
      const data = await api<AutomationPreferences>(`/accounts/${accountId}/automation`, token, { method: 'PUT', signal: controller.signal,
        body: JSON.stringify({ ...values(draft), expected_revision: draft.revision }) });
      if (!controller.signal.aborted) { setDraft(data); setSaved(data); setReview(null); setNotice('Preferences saved. Automation follows your saved schedule; no immediate scan was started.'); }
    } catch (error) { if (!controller.signal.aborted) setError(error instanceof Error ? error.message : 'Unable to save preferences'); }
    finally { if (!controller.signal.aborted) setSaving(false); }
  }
  async function reviewCosts() {
    const controller = new AbortController(); request.current = controller;
    setReviewing(true); setError(''); setReview(null);
    try {
      const data = await api<Review>(`/accounts/${accountId}/cost-alerts`, token, { signal: controller.signal });
      if (!controller.signal.aborted) setReview(data);
    } catch (error) { if (!controller.signal.aborted) setError(error instanceof Error ? error.message : 'Unable to review billing'); }
    finally { if (!controller.signal.aborted) setReviewing(false); }
  }

  return <div className="page-stack">
    <div className="page-heading"><div><p className="eyebrow">A REVIEW THAT KEEPS RUNNING</p><h1>Stay ahead of cloud waste.</h1><p>Scheduled scans, opt-in email reports, and completed-month budget reviews.</p></div><span className="badge neutral">Off until you opt in</span></div>
    {!accounts.length ? <section className="panel empty-state"><h2>Connect AWS to get started.</h2><p>Automation preferences belong to your AWS connection.</p>{onConnect && <button onClick={onConnect}>Connect AWS</button>}</section> : <>
      <section className="panel"><div className="flex flex-wrap items-end gap-4"><label className="account-select">Automation account<select value={accountId} onChange={event => { setSelected(event.target.value); setOffset(0); }}>{accounts.map(a => <option key={a.id} value={a.id}>AWS #{a.id}{a.verified_at ? ' · verified' : ' · setup needed'}</option>)}</select></label><button className="secondary" onClick={() => setReload(v => v + 1)}>Reload saved preferences</button></div><p className="mt-3">All schedules use UTC. Due work is checked once a minute while the worker is running.</p></section>
      {error && <p role="alert" className="error">{error}</p>}
      {notice && <p role="status" className="success">{notice}</p>}
      {!draft && !error && <p role="status">Loading automation preferences…</p>}
      {draft && draft.account_id === accountId && <>
        <form className="panel space-y-5" onSubmit={event => { event.preventDefault(); void save(); }}>
          <h2>Scan schedule and delivery</h2>
          <label className="checkbox-label"><input type="checkbox" checked={draft.enabled} disabled={!verified || saving} onChange={event => setDraft({ ...draft, enabled: event.target.checked })} />Enable scheduled scans</label>
          {!verified && <p>Verify this connection before enabling scheduled scans.</p>}
          <div className="automation-fields"><label>Frequency<select aria-label="Frequency" value={draft.cadence} disabled={saving} onChange={event => setDraft({ ...draft, cadence: event.target.value as 'daily' | 'weekly' })}><option value="daily">Daily</option><option value="weekly">Weekly</option></select></label>
            <label>Day of week<select value={draft.weekday} disabled={draft.cadence !== 'weekly' || saving} onChange={event => setDraft({ ...draft, weekday: Number(event.target.value) })}>{days.map((day, index) => <option key={day} value={index}>{day}</option>)}</select></label>
            <label>Hour (UTC)<input type="number" min={0} max={23} required value={draft.hour_utc} disabled={saving} onChange={event => setDraft({ ...draft, hour_utc: Number(event.target.value) })} /></label></div>
          <label className="checkbox-label"><input type="checkbox" checked={draft.email_reports} disabled={!draft.email_available || saving} onChange={event => setDraft({ ...draft, email_reports: event.target.checked })} />Email a report after each scheduled scan</label>
          <p>{draft.email_available ? 'Email goes only to your verified Google address. No arbitrary recipients or customer webhooks are accepted.' : 'Email requires operator SMTP configuration and verified Google sign-in. Local development login cannot receive reports. Scanning works without email.'}</p>
          <h3>Completed-month cost thresholds</h3><p>These settings do not enforce an AWS budget or forecast the current month. Both increase thresholds must be met, except percentages are undefined for a zero/credit baseline.</p>
          <div className="automation-fields"><label>Monthly budget (optional)<input type="number" min="0.01" max="1000000000" step="0.01" value={draft.budget_monthly || ''} disabled={saving} onChange={event => setDraft({ ...draft, budget_monthly: event.target.value || null })} placeholder="No budget set" /></label>
            <label>Budget currency<input value={draft.budget_currency} pattern="[A-Z]{3}" maxLength={3} required disabled={saving} onChange={event => setDraft({ ...draft, budget_currency: event.target.value.toUpperCase() })} /></label>
            <label>Minimum increase (%)<input type="number" min={1} max={1000} step="0.01" required value={draft.change_percent} disabled={saving} onChange={event => setDraft({ ...draft, change_percent: event.target.value })} /></label>
            <label>Minimum increase (billing currency)<input type="number" min="0.01" max="1000000000" step="0.01" required value={draft.minimum_change} disabled={saving} onChange={event => setDraft({ ...draft, minimum_change: event.target.value })} /></label></div>
          <div className="flex flex-wrap items-center gap-4"><button disabled={saving || reviewing}>{saving ? 'Saving preferences…' : 'Save automation preferences'}</button><span>{dirty ? 'Unsaved changes' : 'Saved preferences'}</span></div>
          <p>Next scheduled run: {saved?.next_run_at ? new Date(saved.next_run_at).toUTCString() : 'Not scheduled'}. Pausing or editing preferences cancels queued runs; already-running read-only scans may finish. Missed runs are not replayed in a burst.</p>
        </form>
        <section className="panel space-y-5"><div className="panel-heading"><div><h2>Completed-month cost review</h2><p>Uses saved thresholds and the existing Cost Explorer cache. A cache miss can make a billed AWS API request.</p></div><button className="secondary" disabled={!verified || dirty || saving || reviewing} onClick={reviewCosts}>{reviewing ? 'Reviewing billing…' : 'Review completed-month costs'}</button></div>{dirty && <p>Save preferences before reviewing costs with the new thresholds.</p>}{review && <CostReview review={review} />}</section>
      </>}
      <section className="panel"><div className="panel-heading"><div><h2>Scheduled run history</h2><p>Scan outcomes and email delivery are recorded separately. Failed email delivery is not a successful notification.</p></div><button className="text-button" onClick={() => setHistoryVersion(v => v + 1)}>Refresh scheduled runs</button></div>
        {historyError && <p role="alert" className="error">{historyError}</p>}
        {!history && !historyError && <p role="status">Loading scheduled runs…</p>}
        {history && (!history.items.length ? <p>No scheduled runs yet. Enabling a schedule never starts a scan immediately.</p> : <><div className="overflow-x-auto" tabIndex={0} role="region" aria-label="Scheduled runs"><table><thead><tr><th>Scheduled for</th><th>Scan</th><th>Email</th><th>Details</th><th>Action</th></tr></thead><tbody>{history.items.map(run => <tr key={run.id}><td>{new Date(run.scheduled_for).toUTCString()}</td><td>{run.status}</td><td>{run.delivery_status.replaceAll('_', ' ')}</td><td>{run.error_message || '—'}</td><td>{run.scan_id && <button className="secondary" onClick={() => onOpenScan(run.scan_id!)}>Open scheduled scan #{run.scan_id}</button>}</td></tr>)}</tbody></table></div><div className="flex flex-wrap items-center gap-4 mt-4"><button className="secondary" disabled={offset === 0} onClick={() => setOffset(Math.max(0, offset - 20))}>Previous scheduled runs</button><span>{history.total} runs · page {Math.floor(offset / 20) + 1}</span><button className="secondary" disabled={offset + 20 >= history.total} onClick={() => setOffset(offset + 20)}>Next scheduled runs</button></div></>)}
      </section>
    </>}
  </div>;
}
