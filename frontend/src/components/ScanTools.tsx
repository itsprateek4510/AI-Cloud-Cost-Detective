import { useEffect, useRef, useState } from 'react';
import { api, downloadFindings, money, type ScanComparison } from '../api';

export function ScanTools({ token, scanId }: { token: string; scanId: number }) {
  const [comparison, setComparison] = useState<ScanComparison | null>(null);
  const [busy, setBusy] = useState('');
  const [error, setError] = useState('');
  const request = useRef<AbortController | null>(null);
  useEffect(() => () => request.current?.abort(), []);

  async function run(action: 'export' | 'compare') {
    const controller = new AbortController();
    request.current = controller;
    setBusy(action); setError('');
    try {
      if (action === 'export') await downloadFindings(scanId, token, controller.signal);
      else {
        const data = await api<ScanComparison>(`/scans/${scanId}/comparison`, token, { signal: controller.signal });
        if (!controller.signal.aborted) setComparison(data);
      }
    } catch (error) {
      if (!controller.signal.aborted) setError(error instanceof Error ? error.message : 'Unable to complete request');
    } finally { if (!controller.signal.aborted) setBusy(''); }
  }

  return <section className="panel space-y-4">
    <h2>Export and compare</h2>
    <div className="flex flex-wrap gap-4">
      <button className="secondary" disabled={!!busy} onClick={() => void run('export')}>{busy === 'export' ? 'Downloading…' : 'Download findings CSV'}</button>
      <button className="secondary" disabled={!!busy} onClick={() => void run('compare')}>{busy === 'compare' ? 'Comparing…' : 'Compare with previous scan'}</button>
    </div>
    {error && <p role="alert" className="error">{error}</p>}
    {comparison && <div aria-live="polite" className="space-y-3">
      <h3>Compared with scan #{comparison.baseline_scan_id}</h3>
      <p>{comparison.new_count} new · {comparison.resolved_count} no longer detected · {comparison.unchanged_count} still detected</p>
      <p>Change in estimated monthly savings opportunity: {money(comparison.savings_change_monthly)}</p>
      <p>No longer detected does not prove a resource was fixed: permissions and scan coverage may differ. This is not realized savings.</p>
      {([['New findings', comparison.new_findings], ['No longer detected', comparison.resolved_findings]] as const).map(([title, findings]) => findings.length > 0 && <details key={title}>
        <summary>{title} ({findings.length})</summary><ul>{findings.map(finding => <li key={finding.id}>{finding.resource_id} · {finding.region} · {finding.title}</li>)}</ul>
      </details>)}
    </div>}
  </section>;
}
