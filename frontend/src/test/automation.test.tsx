import { act, fireEvent, render, screen } from '@testing-library/react';
import { vi } from 'vitest';
import { Automation } from '../pages/Automation';
import { accounts } from './fixtures';

const preferences = { account_id: 1, enabled: false, cadence: 'weekly', weekday: 0, hour_utc: 9,
  email_reports: false, budget_monthly: '120.00', budget_currency: 'USD', change_percent: '20.00',
  minimum_change: '10.00', revision: 0, next_run_at: null, last_dispatched_at: null, email_available: false };
const respond = (data: unknown, status = 200) => ({ ok: status < 400, status, json: async () => data });
const history = { items: [], total: 0, limit: 20, offset: 0 };

test('automation loads saved preferences without scanning or fetching billing', async () => {
  const fetcher = vi.fn().mockImplementation((url: string) => Promise.resolve(respond(url.includes('schedule-runs') ? history : preferences)));
  vi.stubGlobal('fetch', fetcher);
  render(<Automation token="token" accounts={accounts} onOpenScan={vi.fn()} />);
  expect(await screen.findByRole('checkbox', { name: 'Enable scheduled scans' })).not.toBeChecked();
  expect(screen.getByRole('checkbox', { name: 'Email a report after each scheduled scan' })).toBeDisabled();
  expect(fetcher).toHaveBeenCalledTimes(2);
  expect(fetcher.mock.calls.every(([, options]) => !options.method)).toBe(true);
});

test('customer can save a daily schedule and pause it with revision checks', async () => {
  const fetcher = vi.fn().mockImplementation((url: string, options: RequestInit) => {
    if (url.includes('schedule-runs')) return Promise.resolve(respond(history));
    if (options.method === 'PUT') {
      const body = JSON.parse(options.body as string);
      return Promise.resolve(respond({ ...preferences, ...body, revision: body.expected_revision + 1, next_run_at: body.enabled ? '2026-10-28T10:00:00Z' : null }));
    }
    return Promise.resolve(respond(preferences));
  });
  vi.stubGlobal('fetch', fetcher);
  render(<Automation token="token" accounts={accounts} onOpenScan={vi.fn()} />);
  fireEvent.click(await screen.findByRole('checkbox', { name: 'Enable scheduled scans' }));
  fireEvent.change(screen.getByLabelText('Frequency'), { target: { value: 'daily' } });
  fireEvent.change(screen.getByLabelText('Hour (UTC)'), { target: { value: '10' } });
  await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Save automation preferences' })); });
  expect(await screen.findByText(/Preferences saved/)).toBeInTheDocument();
  const call = fetcher.mock.calls.find(([, options]) => options.method === 'PUT')!;
  expect(JSON.parse(call[1].body)).toMatchObject({ enabled: true, cadence: 'daily', hour_utc: 10, expected_revision: 0 });
  expect(JSON.parse(call[1].body)).not.toHaveProperty('email_available');
  fireEvent.click(screen.getByRole('checkbox', { name: 'Enable scheduled scans' }));
  await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Save automation preferences' })); });
  const writes = fetcher.mock.calls.filter(([, options]) => options.method === 'PUT');
  expect(JSON.parse(writes[1][1].body)).toMatchObject({ enabled: false, expected_revision: 1 });
  expect(screen.getByRole('checkbox', { name: 'Enable scheduled scans' })).not.toBeChecked();
});

test('cost review is explicit and displays completed-month alerts and drivers', async () => {
  const review = { available: true, currency: 'USD', latest_month: '2026-09', previous_month: '2026-08', latest_total: '150.00',
    previous_total: '100.00', change_amount: '50.00', change_percent: '50.00', budget_status: 'exceeded', budget_monthly: '120.00',
    alerts: [{ code: 'budget_exceeded', title: 'Completed month exceeded your budget', detail: 'September exceeded the budget.' }],
    drivers: [{ service: 'Amazon EC2', change_amount: '50.00' }] };
  const fetcher = vi.fn().mockImplementation((url: string) => Promise.resolve(respond(url.includes('cost-alerts') ? review : url.includes('schedule-runs') ? history : preferences)));
  vi.stubGlobal('fetch', fetcher);
  render(<Automation token="token" accounts={accounts} onOpenScan={vi.fn()} />);
  fireEvent.click(await screen.findByRole('button', { name: 'Review completed-month costs' }));
  expect(await screen.findByRole('heading', { name: 'Completed month exceeded your budget' })).toBeInTheDocument();
  expect(screen.getByText('Amazon EC2')).toBeInTheDocument();
  expect(fetcher.mock.calls.filter(([url]) => url.includes('cost-alerts'))).toHaveLength(1);
});

test('schedule history opens the stored scan and shows email failure honestly', async () => {
  const run = { id: 1, scan_id: 10, scheduled_for: '2026-10-26T09:00:00Z', status: 'completed', delivery_status: 'failed',
    error_message: 'Email delivery could not be confirmed.', completed_at: '2026-10-26T09:02:00Z' };
  vi.stubGlobal('fetch', vi.fn().mockImplementation((url: string) => Promise.resolve(respond(url.includes('schedule-runs') ? { ...history, items: [run], total: 1 } : preferences))));
  const onOpen = vi.fn();
  render(<Automation token="token" accounts={accounts} onOpenScan={onOpen} />);
  fireEvent.click(await screen.findByRole('button', { name: 'Open scheduled scan #10' }));
  expect(onOpen).toHaveBeenCalledWith(10);
  expect(screen.getByText('Email delivery could not be confirmed.')).toBeInTheDocument();
});

test('preferences conflict preserves unsaved inputs and reports the conflict', async () => {
  vi.stubGlobal('fetch', vi.fn().mockImplementation((url: string, options: RequestInit) => Promise.resolve(options.method === 'PUT'
    ? respond({ detail: 'Preferences changed elsewhere. Reload first.' }, 409) : respond(url.includes('schedule-runs') ? history : preferences))));
  render(<Automation token="token" accounts={accounts} onOpenScan={vi.fn()} />);
  fireEvent.change(await screen.findByLabelText('Monthly budget (optional)'), { target: { value: '200' } });
  fireEvent.click(screen.getByRole('button', { name: 'Save automation preferences' }));
  expect(await screen.findByRole('alert')).toHaveTextContent('Preferences changed elsewhere');
  expect(screen.getByLabelText('Monthly budget (optional)')).toHaveValue(200);
});

test('fictional automation preview never calls the live API or enables schedules', () => {
  const fetcher = vi.fn(); vi.stubGlobal('fetch', fetcher);
  render(<Automation token="" accounts={[]} onOpenScan={vi.fn()} demo />);
  expect(screen.getByText(/Fictional preview/)).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Save automation preferences' })).not.toBeInTheDocument();
  expect(fetcher).not.toHaveBeenCalled();
});

test('estimated billing explains why no confirmed cost alert was generated', async () => {
  vi.stubGlobal('fetch', vi.fn().mockImplementation((url: string) => Promise.resolve(respond(url.includes('cost-alerts')
    ? { available: false, reason: 'estimated_billing', alerts: [], drivers: [] } : url.includes('schedule-runs') ? history : preferences))));
  render(<Automation token="token" accounts={accounts} onOpenScan={vi.fn()} />);
  fireEvent.click(await screen.findByRole('button', { name: 'Review completed-month costs' }));
  expect(await screen.findByText(/AWS still marks this billing data as estimated/)).toBeInTheDocument();
  expect(screen.getByText(/Unavailable does not mean zero spend/)).toBeInTheDocument();
});
