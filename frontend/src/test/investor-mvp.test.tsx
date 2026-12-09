import { act, fireEvent, render, screen, within } from '@testing-library/react';
import { vi } from 'vitest';
import App from '../App';
import { Overview } from '../pages/Overview';
import { Actions } from '../pages/Actions';
import { samplePortfolio, sampleOpportunities } from '../sample';

const respond = (data: unknown, status = 200) => ({ ok: status < 400, status, json: async () => data });

test('live overview loads the entire portfolio without starting AWS scans', async () => {
  const fetcher = vi.fn().mockResolvedValue(respond(samplePortfolio));
  vi.stubGlobal('fetch', fetcher);
  render(<Overview token="token" accounts={[]} scanId={null} demo={false} onConnect={vi.fn()} onScan={vi.fn()} onFindings={vi.fn()} onActions={vi.fn()} />);
  await screen.findByText('$1,127.88');
  expect(screen.getByRole('heading', { name: 'Account coverage' })).toBeInTheDocument();
  expect(screen.getByText(/not realized savings/i)).toBeInTheDocument();
  expect(fetcher.mock.calls[0][0]).toContain('/portfolio');
  expect(fetcher).toHaveBeenCalledTimes(1);
});

test('actions save status, owner and context with optimistic concurrency', async () => {
  const item = sampleOpportunities[0];
  const fetcher = vi.fn().mockImplementation((url: string, options: RequestInit) => Promise.resolve(options.method === 'PUT'
    ? respond({ ...item.review, status: 'in_progress', owner: 'Platform', note: 'Review backups', revision: 1 })
    : respond({ items: [item], total: 1, limit: 20, offset: 0 })));
  vi.stubGlobal('fetch', fetcher);
  render(<Actions token="token" onOpenScan={vi.fn()} />);
  const card = await screen.findByRole('article', { name: item.title });
  fireEvent.change(within(card).getByLabelText('Review status'), { target: { value: 'in_progress' } });
  fireEvent.change(within(card).getByLabelText('Owner / team'), { target: { value: 'Platform' } });
  fireEvent.change(within(card).getByLabelText('Review notes'), { target: { value: 'Review backups' } });
  await act(async () => { fireEvent.click(within(card).getByRole('button', { name: 'Save review' })); });
  const request = fetcher.mock.calls.find(([, options]) => options.method === 'PUT')!;
  expect(JSON.parse(request[1].body)).toEqual({ status: 'in_progress', owner: 'Platform', note: 'Review backups', expected_revision: 0 });
  expect(await screen.findByText(/Review saved/)).toBeInTheDocument();
});

test('review conflicts keep the draft and do not claim success', async () => {
  const item = sampleOpportunities[0];
  vi.stubGlobal('fetch', vi.fn().mockResolvedValueOnce(respond({ items: [item], total: 1, limit: 20, offset: 0 }))
    .mockResolvedValueOnce(respond({ detail: 'Updated elsewhere. Refresh first.' }, 409)));
  render(<Actions token="token" onOpenScan={vi.fn()} />);
  const card = await screen.findByRole('article', { name: item.title });
  fireEvent.change(within(card).getByLabelText('Review notes'), { target: { value: 'Keep my draft' } });
  fireEvent.click(within(card).getByRole('button', { name: 'Save review' }));
  expect(await screen.findByRole('alert')).toHaveTextContent('Updated elsewhere');
  expect(within(card).getByLabelText('Review notes')).toHaveValue('Keep my draft');
  expect(screen.queryByText(/Review saved/)).not.toBeInTheDocument();
});

test('pitch demo reviews persist across navigation without touching live APIs', async () => {
  const fetcher = vi.fn();
  vi.stubGlobal('fetch', fetcher);
  render(<App />);
  fireEvent.click(screen.getByRole('button', { name: 'Explore sample workspace' }));
  fireEvent.click(screen.getByRole('button', { name: '2 · Prioritize' }));
  const card = screen.getAllByRole('article')[0];
  fireEvent.change(within(card).getByLabelText('Review status'), { target: { value: 'in_progress' } });
  fireEvent.change(within(card).getByLabelText('Owner / team'), { target: { value: 'Demo team' } });
  await act(async () => { fireEvent.click(within(card).getByRole('button', { name: 'Save review' })); });
  fireEvent.click(screen.getByRole('button', { name: '1 · Discover' }));
  expect(screen.getByText('Demo team', { exact: false })).toBeInTheDocument();
  expect(screen.getByLabelText('In progress reviews')).toHaveTextContent('1');
  fireEvent.click(screen.getByRole('button', { name: '2 · Prioritize' }));
  expect(within(screen.getAllByRole('article')[0]).getByLabelText('Owner / team')).toHaveValue('Demo team');
  expect(fetcher).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Exit sample workspace' }));
});

test('demo completion changes review workload but never claims realized savings', async () => {
  vi.stubGlobal('fetch', vi.fn());
  render(<Overview token="" accounts={[]} scanId={null} demo onConnect={vi.fn()} onScan={vi.fn()} onFindings={vi.fn()}
    demoReviews={{ 1: { status: 'resolved', owner: 'Platform', note: 'Self-reported', revision: 1, updated_at: null } }} />);
  expect(screen.getByLabelText('Marked done reviews')).toHaveTextContent('1');
  expect(screen.getByText(/Open work: \$45.99/)).toBeInTheDocument();
  expect(screen.getByText('$1,127.88')).toBeInTheDocument();
  const next = screen.getByRole('region', { name: 'Next best actions' });
  expect(within(next).queryByText(sampleOpportunities[0].title)).not.toBeInTheDocument();
  expect(fetch).not.toHaveBeenCalled();
});

test('executive brief is print-ready and labels sample data', () => {
  const print = vi.spyOn(window, 'print').mockImplementation(() => {});
  render(<Overview token="" accounts={[]} scanId={null} demo onConnect={vi.fn()} onScan={vi.fn()} onFindings={vi.fn()} />);
  fireEvent.click(screen.getByRole('button', { name: 'Open executive brief' }));
  const brief = screen.getByRole('region', { name: 'Executive cost review' });
  expect(within(brief).getByText(/Fictional sample/)).toBeInTheDocument();
  expect(within(brief).getByText(/not realized savings/)).toBeInTheDocument();
  fireEvent.click(within(brief).getByRole('button', { name: 'Print / save PDF' }));
  expect(print).toHaveBeenCalledOnce();
  fireEvent.click(within(brief).getByRole('button', { name: 'Close brief' }));
  expect(screen.queryByRole('region', { name: 'Executive cost review' })).not.toBeInTheDocument();
});
