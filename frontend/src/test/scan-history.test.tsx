import { act, fireEvent, render, screen } from '@testing-library/react';
import { vi } from 'vitest';
import { Scans } from '../pages/Scans';
import { accounts, scan } from './fixtures';

const respond = (data: unknown, status = 200) => ({ ok: status < 400, status, json: async () => data });
const summary = { ...scan, findings: undefined, skipped_checks_count: 0, started_at: scan.created_at };

test('scan history loads previous scans without starting another scan', async () => {
  const fetcher = vi.fn().mockResolvedValue(respond({ items: [summary], total: 1, limit: 20, offset: 0 }));
  vi.stubGlobal('fetch', fetcher);
  const onScan = vi.fn();
  render(<Scans token="token" accounts={accounts} scanId={null} onScan={onScan} />);
  fireEvent.click(screen.getByRole('button', { name: 'Load scan history' }));
  fireEvent.click(await screen.findByRole('button', { name: 'Open scan #10' }));
  expect(onScan).toHaveBeenCalledWith(10);
  expect(fetcher).toHaveBeenCalledTimes(1);
  expect(fetcher.mock.calls[0][0]).toContain('/scans?');
  expect(fetcher.mock.calls[0][1].method).toBeUndefined();
});

test('scan history supports filters, pagination and errors', async () => {
  const fetcher = vi.fn()
    .mockResolvedValueOnce(respond({ items: [summary], total: 21, limit: 20, offset: 0 }))
    .mockResolvedValueOnce(respond({ items: [{ ...summary, scan_id: 9 }], total: 21, limit: 20, offset: 20 }))
    .mockResolvedValueOnce(respond({ detail: 'History temporarily unavailable' }, 503));
  vi.stubGlobal('fetch', fetcher);
  render(<Scans token="token" accounts={accounts} scanId={null} onScan={vi.fn()} />);
  fireEvent.click(screen.getByRole('button', { name: 'Load scan history' }));
  await screen.findByRole('button', { name: 'Open scan #10' });
  fireEvent.click(screen.getByRole('button', { name: 'Next page' }));
  await screen.findByRole('button', { name: 'Open scan #9' });
  expect(fetcher.mock.calls[1][0]).toContain('offset=20');
  fireEvent.change(screen.getByLabelText('History status'), { target: { value: 'failed' } });
  expect(screen.getByRole('button', { name: 'Previous page' })).toBeDisabled();
  fireEvent.click(screen.getByRole('button', { name: 'Refresh scan history' }));
  expect(await screen.findByRole('alert')).toHaveTextContent('History temporarily unavailable');
  expect(fetcher.mock.calls[2][0]).toContain('status=failed');
  expect(fetcher.mock.calls[2][0]).toContain('offset=0');
});

test('completed scan can download findings using an authenticated request', async () => {
  const createUrl = vi.fn().mockReturnValue('blob:findings');
  const revokeUrl = vi.fn();
  vi.stubGlobal('URL', Object.assign(class extends URL {}, { createObjectURL: createUrl, revokeObjectURL: revokeUrl }));
  vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});
  const fetcher = vi.fn().mockImplementation((url: string) => Promise.resolve(url.endsWith('.csv')
    ? { ok: true, blob: async () => new Blob(['title\nReview']) }
    : respond(scan)));
  vi.stubGlobal('fetch', fetcher);
  render(<Scans token="token" accounts={accounts} scanId={10} onScan={vi.fn()} />);
  fireEvent.click(await screen.findByRole('button', { name: 'Download findings CSV' }));
  await act(async () => {});
  expect(fetcher.mock.calls[1][0]).toContain('/scans/10/findings.csv');
  expect(fetcher.mock.calls[1][1].headers.Authorization).toBe('Bearer token');
  expect(createUrl).toHaveBeenCalledOnce();
  expect(revokeUrl).toHaveBeenCalledWith('blob:findings');
});

test('scan comparison is explicit and explains coverage limits', async () => {
  const fetcher = vi.fn().mockResolvedValueOnce(respond(scan)).mockResolvedValueOnce(respond({
    scan_id: 10, baseline_scan_id: 9, new_count: 1, resolved_count: 2, unchanged_count: 3,
    savings_change_monthly: '-8.00', new_findings: [scan.findings[0]], resolved_findings: [],
  }));
  vi.stubGlobal('fetch', fetcher);
  render(<Scans token="token" accounts={accounts} scanId={10} onScan={vi.fn()} />);
  fireEvent.click(await screen.findByRole('button', { name: 'Compare with previous scan' }));
  expect(await screen.findByText(/Compared with scan #9/)).toBeInTheDocument();
  expect(screen.getByText(/1 new · 2 no longer detected · 3 still detected/)).toBeInTheDocument();
  expect(screen.getByText(/does not prove/)).toBeInTheDocument();
});

test('CSV errors do not produce a download', async () => {
  const fetcher = vi.fn().mockResolvedValueOnce(respond(scan)).mockResolvedValueOnce(respond({ detail: 'Forbidden' }, 403));
  vi.stubGlobal('fetch', fetcher);
  render(<Scans token="token" accounts={accounts} scanId={10} onScan={vi.fn()} />);
  fireEvent.click(await screen.findByRole('button', { name: 'Download findings CSV' }));
  expect(await screen.findByRole('alert')).toHaveTextContent('Forbidden');
});
