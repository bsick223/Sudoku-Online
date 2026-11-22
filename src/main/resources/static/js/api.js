// JSON calls to the Java back end. State-changing requests carry the CSRF token that Spring
// Security puts in the XSRF-TOKEN cookie; if it has expired, the token is refreshed and the
// request retried once.

export class ApiError extends Error {
  constructor(status, body) {
    super(body?.error || (status === 0 ? "Can't reach the server. Check your connection." : `Request failed (${status}).`));
    this.status = status;
    this.field = body?.field || null;
    this.code = body?.code || null;
  }
}

function readCookie(name) {
  const match = document.cookie.split('; ').find((part) => part.startsWith(`${name}=`));
  return match ? decodeURIComponent(match.slice(name.length + 1)) : null;
}

async function primeCsrfToken() {
  await fetch('/api/csrf', { credentials: 'same-origin', headers: { Accept: 'application/json' } });
}

async function request(method, url, body, allowRetry = true) {
  const options = { method, credentials: 'same-origin', headers: { Accept: 'application/json' } };
  if (body !== undefined) {
    options.headers['Content-Type'] = 'application/json';
    options.body = JSON.stringify(body);
  }
  if (method !== 'GET') {
    if (!readCookie('XSRF-TOKEN')) await primeCsrfToken();
    const token = readCookie('XSRF-TOKEN');
    if (token) options.headers['X-XSRF-TOKEN'] = token;
  }
  let response;
  try {
    response = await fetch(url, options);
  } catch {
    throw new ApiError(0, null);
  }
  if (response.status === 204) return null;
  const data = await response.json().catch(() => null);
  if (response.status === 403 && data?.code === 'csrf' && allowRetry) {
    await primeCsrfToken();
    return request(method, url, body, false);
  }
  if (!response.ok) throw new ApiError(response.status, data);
  return data;
}

export const api = {
  get: (url) => request('GET', url),
  post: (url, body = {}) => request('POST', url, body),
  put: (url, body) => request('PUT', url, body),
};
