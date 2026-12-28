export class ApiError extends Error {
  constructor(message: string, readonly status: number, readonly code = '') { super(message); }
}

export const signedOut = new EventTarget();

export async function api<T>(method: string, path: string, body?: unknown): Promise<T> {
  let r: Response;
  try {
    r = await fetch('/api' + path, {
      method, headers: method === 'GET' ? {} : { 'X-JobHunt': '1' },
      body: body === undefined ? undefined : typeof body === 'string' || body instanceof Blob ? body : JSON.stringify(body),
    });
  } catch { throw new ApiError('jobHunt is not running. Open the app again.', 0); }
  const data = await r.json().catch(() => ({}));
  if (!r.ok) {
    if (r.status === 401 && data.code === 'signed_out') signedOut.dispatchEvent(new Event('out'));
    throw new ApiError(data.error ?? 'Something went wrong.', r.status, data.code);
  }
  return data;
}

export const get = <T,>(path: string) => api<T>('GET', path);

export const post = <T,>(path: string, body: unknown = {}) => api<T>('POST', path, body);
