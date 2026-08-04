/**
 * Minimal API client — the same request/error shape as BloomSocial's `src/api/client.ts`, with the
 * auth-token plumbing removed because the POC has no login.
 *
 * The important part to keep on merge is {@link ApiException}: it carries `reconnectRequired`, which
 * is how a page tells "this Pinterest account needs reconnecting" apart from any other failure.
 */

const API_BASE_URL: string =
  (import.meta.env.VITE_API_BASE_URL as string | undefined) ?? 'http://localhost:8081';

export interface ApiError {
  status: number;
  error?: string;
  message?: string;
  /** Pinterest's own error code, unrelated to the HTTP status. */
  code?: number;
  provider?: string;
  reconnectRequired?: boolean;
  timestamp?: string;
  path?: string;
}

export class ApiException extends Error {
  readonly status: number;
  readonly data?: ApiError;

  constructor(status: number, message: string, data?: ApiError) {
    super(message);
    this.name = 'ApiException';
    this.status = status;
    this.data = data;
  }

  /** True when the only fix is running the connect flow again. */
  get reconnectRequired(): boolean {
    return this.data?.reconnectRequired === true;
  }
}

type RequestMethod = 'GET' | 'POST' | 'DELETE';

interface RequestOptions {
  method?: RequestMethod;
  body?: unknown;
}

async function parseError(response: Response): Promise<ApiError> {
  try {
    return { status: response.status, ...(await response.json()) };
  } catch {
    return { status: response.status, message: response.statusText || 'An unknown error occurred' };
  }
}

export async function apiRequest<T>(endpoint: string, options: RequestOptions = {}): Promise<T> {
  const { method = 'GET', body } = options;

  let response: Response;
  try {
    response = await fetch(`${API_BASE_URL}${endpoint}`, {
      method,
      headers: { 'Content-Type': 'application/json' },
      cache: 'no-store',
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    // fetch only rejects on a network-level failure — nearly always "the backend isn't running".
    throw new ApiException(0, `Could not reach the POC backend at ${API_BASE_URL}. Is it running?`);
  }

  if (response.status === 204) {
    return undefined as T;
  }
  if (!response.ok) {
    const data = await parseError(response);
    throw new ApiException(response.status, data.message || data.error || 'Request failed', data);
  }
  return (await response.json()) as T;
}

export const api = {
  get: <T>(endpoint: string) => apiRequest<T>(endpoint, { method: 'GET' }),
  post: <T>(endpoint: string, body?: unknown) => apiRequest<T>(endpoint, { method: 'POST', body }),
  delete: <T>(endpoint: string) => apiRequest<T>(endpoint, { method: 'DELETE' }),
};

export { API_BASE_URL };
