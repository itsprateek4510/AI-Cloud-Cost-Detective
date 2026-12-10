// An explicit URL wins (split deployments). Vite's dev server talks to the
// backend on 8000; a production build is served by that same backend, so it
// calls its own origin with no configuration.
const configuredApiBaseUrl = import.meta.env.VITE_API_BASE_URL?.trim();
export const API_BASE_URL = (configuredApiBaseUrl
  || (import.meta.env.DEV ? 'http://localhost:8000' : '')).replace(/\/$/, '');

export interface Account {
  id: number;
  role_arn: string | null;
  external_id: string;
  verified_at: string | null;
}

export interface Finding {
  id: number;
  rule_id: string;
  resource_id: string;
  resource_type: string;
  region: string;
  severity: string;
  title: string;
  description: string;
  savings_monthly: string;
  details: Record<string, unknown>;
}

export interface Scan {
  scan_id: number;
  account_id: number;
  status: 'pending' | 'running' | 'completed' | 'failed';
  progress: number;
  totals: { findings_count: number; savings_monthly: string };
  findings: Finding[];
  skipped_checks: { rule_id: string; region: string; resource_id?: string | null; reason: string; detail: string }[];
  error_message: string | null;
  created_at: string;
  completed_at: string | null;
}

export interface AIReportResponse {
  scan_id: number;
  ai_summary_unavailable: boolean;
  report: {
    executive_summary: string;
    top_actions: { title: string; why: string; fix_hint: string; finding_ids: number[] }[];
    risks: string[];
  } | null;
}

export interface ScanHistory {
  items: (Omit<Scan, 'findings' | 'skipped_checks'> & { skipped_checks_count: number; started_at: string | null })[];
  total: number;
  limit: number;
  offset: number;
}

export interface ScanComparison {
  scan_id: number;
  baseline_scan_id: number;
  new_count: number;
  resolved_count: number;
  unchanged_count: number;
  savings_change_monthly: string;
  new_findings: Finding[];
  resolved_findings: Finding[];
}

export type ReviewStatus = 'open' | 'in_progress' | 'resolved' | 'dismissed';
export interface Review {
  status: ReviewStatus;
  owner: string;
  note: string;
  revision: number;
  updated_at: string | null;
}
export interface Opportunity extends Finding {
  account_id: number;
  scan_id: number;
  review: Review;
}
export interface Opportunities {
  items: Opportunity[];
  total: number;
  limit: number;
  offset: number;
}
export interface Portfolio {
  generated_at: string;
  connection_count: number;
  verified_connections: number;
  assessed_accounts: number;
  duplicate_connections: number;
  stale_accounts: number;
  skipped_checks_count: number;
  totals: { findings_count: number; savings_monthly: string; annualized_opportunity: string; actionable_monthly: string };
  review_counts: Record<ReviewStatus, number>;
  by_service: { service: string; findings_count: number; savings_monthly: string }[];
  accounts: { account_id: number; verified: boolean; included_in_totals: boolean; latest_scan_id: number | null;
    latest_status: string | null; completed_scan_id: number | null; last_scanned_at: string | null;
    stale: boolean; findings_count: number; savings_monthly: string; skipped_checks_count: number }[];
  top_opportunities: Opportunity[];
}

export interface AutomationPreferences {
  account_id: number;
  enabled: boolean;
  cadence: 'daily' | 'weekly';
  weekday: number;
  hour_utc: number;
  email_reports: boolean;
  budget_monthly: string | null;
  budget_currency: string;
  change_percent: string;
  minimum_change: string;
  revision: number;
  next_run_at: string | null;
  last_dispatched_at: string | null;
  email_available: boolean;
}
export interface ScheduleHistory {
  items: { id: number; scan_id: number | null; scheduled_for: string; status: string; delivery_status: string;
    error_message: string | null; completed_at: string | null }[];
  total: number;
  limit: number;
  offset: number;
}
export interface CostReview {
  available: boolean;
  reason: string | null;
  currency: string | null;
  latest_month: string | null;
  previous_month: string | null;
  latest_total: string | null;
  previous_total: string | null;
  change_amount: string | null;
  change_percent: string | null;
  budget_status: string;
  budget_monthly: string | null;
  alerts: { code: string; title: string; detail: string }[];
  drivers: { service: string; change_amount: string }[];
}

export class ApiError extends Error {
  constructor(message: string, public status: number) { super(message); }
}

function responseError(status: number, data: { detail?: unknown } | null) {
  return new ApiError(status === 401 ? 'Your session expired. Sign out and sign in again.'
    : typeof data?.detail === 'string' ? data.detail : `Request failed (${status})`, status);
}

export async function api<T>(path: string, token: string, options: RequestInit = {}): Promise<T> {
  const response = await fetch(`${API_BASE_URL}${path}`, {
    ...options,
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}`, ...options.headers },
  });
  const data = await response.json().catch(() => null);
  if (!response.ok) {
    throw responseError(response.status, data);
  }
  return data as T;
}

export async function downloadFile(path: string, filename: string, token: string, signal: AbortSignal) {
  const response = await fetch(`${API_BASE_URL}${path}`, {
    headers: { Authorization: `Bearer ${token}` }, signal,
  });
  if (!response.ok) throw responseError(response.status, await response.json().catch(() => null));
  const blob = await response.blob();
  if (signal.aborted) return;
  const url = URL.createObjectURL(blob);
  try {
    const link = document.createElement('a');
    link.href = url;
    link.download = filename;
    link.click();
  } finally { URL.revokeObjectURL(url); }
}

export function downloadFindings(scanId: number, token: string, signal: AbortSignal) {
  return downloadFile(`/scans/${scanId}/findings.csv`, `scan-${scanId}-findings.csv`, token, signal);
}

export function money(value: string) {
  return Number(value).toLocaleString('en-US', { style: 'currency', currency: 'USD' });
}
