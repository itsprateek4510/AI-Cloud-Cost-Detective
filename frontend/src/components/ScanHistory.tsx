import { useEffect, useRef, useState } from 'react';
import { api, money, type Account, type ScanHistory as History } from '../api';

export function ScanHistory({ token, accounts, onOpen }: { token: string; accounts: Account[]; onOpen: (id: number) => void }) {
  const [history, setHistory] = useState<History | null>(null);
  const [accountId, setAccountId] = useState('');
  const [status, setStatus] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [appliedFilters, setAppliedFilters] = useState('');
  const filters = `${accountId}:${status}`;
  const filtersChanged = !!history && filters !== appliedFilters;
  const request = useRef<AbortController | null>(null);
  useEffect(() => () => request.current?.abort(), []);

  async function load(offset = 0) {
    request.current?.abort();
    const controller = new AbortController();
    request.current = controller;
    setLoading(true); setError('');
    const query = new URLSearchParams({ limit: '20', offset: String(offset) });
    if (accountId) query.set('account_id', accountId);
    if (status) query.set('status', status);
    try {
      const data = await api<History>(`/scans?${query}`, token, { signal: controller.signal });
      if (!controller.signal.aborted) { setHistory(data); setAppliedFilters(filters); }
    } catch (error) {
      if (!controller.signal.aborted) setError(error instanceof Error ? error.message : 'Unable to load history');
    } finally { if (!controller.signal.aborted) setLoading(false); }
  }

  return <section className="panel space-y-4">
    <h2>Scan history</h2><p>Reopen saved findings and reports without running AWS checks again.</p>
    <div className="flex flex-wrap items-end gap-4">
      <label>History account<select value={accountId} onChange={e => setAccountId(e.target.value)} disabled={loading}>
        <option value="">All accounts</option>{accounts.map(account => <option key={account.id} value={account.id}>AWS #{account.id}</option>)}
      </select></label>
      <label>History status<select value={status} onChange={e => setStatus(e.target.value)} disabled={loading}>
        <option value="">All statuses</option>{['pending', 'running', 'completed', 'failed'].map(value => <option key={value}>{value}</option>)}
      </select></label>
      <button className="secondary" disabled={loading} onClick={() => void load()}>{loading ? 'Loading history…' : history ? 'Refresh scan history' : 'Load scan history'}</button>
    </div>
    {error && <p role="alert" className="error">{error}</p>}
    {filtersChanged && <p>Filters changed. Refresh scan history to apply them.</p>}
    {history && <>
      {!history.items.length ? <p>No scans match these filters.</p> : <div className="overflow-x-auto" role="region" aria-label="Scan history table" tabIndex={0}><table>
        <thead><tr><th>Scan</th><th>Account</th><th>Created</th><th>Status</th><th>Findings</th><th>Est. savings / month</th><th>Coverage</th><th>Action</th></tr></thead>
        <tbody>{history.items.map(scan => <tr key={scan.scan_id}>
          <td>#{scan.scan_id}</td><td>#{scan.account_id}</td><td>{new Date(scan.created_at).toLocaleString()}</td>
          <td>{scan.status}</td><td>{scan.totals.findings_count}</td><td>{money(scan.totals.savings_monthly)}</td><td>{scan.skipped_checks_count} skipped</td>
          <td><button className="secondary" onClick={() => onOpen(scan.scan_id)}>Open scan #{scan.scan_id}</button></td>
        </tr>)}</tbody>
      </table></div>}
      <div className="flex flex-wrap items-center gap-4">
        <span>{history.total} scans · page {Math.floor(history.offset / history.limit) + 1}</span>
        <button className="secondary" disabled={loading || filtersChanged || !history.offset} onClick={() => void load(Math.max(0, history.offset - history.limit))}>Previous page</button>
        <button className="secondary" disabled={loading || filtersChanged || history.offset + history.limit >= history.total} onClick={() => void load(history.offset + history.limit)}>Next page</button>
      </div>
    </>}
  </section>;
}
