// API client for the Spring Boot backend.
//
// In development the Vite dev server proxies /api to http://localhost:8080
// (see vite.config.js), so the browser talks to the same origin it loaded
// the page from. That avoids CORS problems and works whether Wilson opens
// localhost:5173 or 127.0.0.1:5173. Set VITE_API_BASE to call a backend on
// another host directly.
//
// Error model (important for honest Live/Demo behaviour):
// - ApiError with status 0  -> backend unreachable (network error / timeout).
//   Only this case may fall back to demo data.
// - ApiError with status >0 -> backend answered (401 wrong password,
//   409 slot already booked, 500 server error...). The UI must show the
//   server's message instead of silently pretending demo data is real.
const API_BASE = import.meta.env.VITE_API_BASE || '';

export class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
  }
  get unreachable() {
    return this.status === 0;
  }
}

async function request(path, options = {}, timeoutMs = 8000) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  let response;
  try {
    const token = localStorage.getItem('campuspark-token');
    response = await fetch(`${API_BASE}${path}`, {
      ...options,
      signal: controller.signal,
      headers: {
        'Content-Type': 'application/json',
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...(options.headers || {})
      }
    });
  } catch {
    throw new ApiError(0, 'Backend unreachable');
  } finally {
    clearTimeout(timer);
  }
  if (response.status === 204) return null;
  let body = null;
  try { body = await response.json(); } catch { /* non-JSON body */ }
  if (!response.ok) {
    throw new ApiError(response.status, body?.message || `Server error (${response.status})`);
  }
  return body;
}

export const api = {
  /** True when the Spring Boot backend answers, false when it is down. */
  async health() {
    try {
      const result = await request('/api/health', {}, 3000);
      return result?.status === 'UP';
    } catch {
      return false;
    }
  },
  async login(campusId, password) {
    const result = await request('/api/auth/login', {
      method: 'POST',
      body: JSON.stringify({ campusId, password })
    }, 10000);
    if (result?.token) localStorage.setItem('campuspark-token', result.token);
    return result;
  },
  async register(payload) {
    const result = await request('/api/auth/register', {
      method: 'POST',
      body: JSON.stringify(payload)
    }, 10000);
    if (result?.token) localStorage.setItem('campuspark-token', result.token);
    return result;
  },
  me() { return request('/api/auth/me'); },
  updateProfile(payload) {
    return request('/api/auth/me', { method: 'PUT', body: JSON.stringify(payload) }, 10000);
  },
  zones() { return request('/api/parking/zones'); },

  /**
   * Real-time availability stream (Server-Sent Events).
   *
   * The browser's built-in EventSource cannot send the JWT Authorization
   * header, so this reads the same SSE stream with fetch() instead and
   * parses the `event:` / `data:` blocks itself. It reconnects on its own
   * if the stream drops, reports connection state through onStatus, and
   * returns an unsubscribe function. While the stream is down the caller
   * falls back to polling, so availability never silently goes stale.
   */
  subscribeAvailability(onEvent, onStatus) {
    const controller = new AbortController();
    const wait = (ms) => new Promise((resolve) => { setTimeout(resolve, ms); });
    (async () => {
      while (!controller.signal.aborted) {
        try {
          const token = localStorage.getItem('campuspark-token');
          const response = await fetch(`${API_BASE}/api/parking/availability/stream`, {
            signal: controller.signal,
            headers: {
              Accept: 'text/event-stream',
              ...(token ? { Authorization: `Bearer ${token}` } : {})
            }
          });
          if (!response.ok || !response.body) throw new Error(`stream ${response.status}`);
          onStatus(true);
          const reader = response.body.getReader();
          const decoder = new TextDecoder();
          let buffer = '';
          for (;;) {
            const { done, value } = await reader.read();
            if (done) break;
            buffer += decoder.decode(value, { stream: true }).replace(/\r\n/g, '\n');
            let split = buffer.indexOf('\n\n');
            while (split >= 0) {
              const block = buffer.slice(0, split);
              buffer = buffer.slice(split + 2);
              let eventName = 'message';
              const dataLines = [];
              for (const line of block.split('\n')) {
                if (line.startsWith('event:')) eventName = line.slice(6).trim();
                if (line.startsWith('data:')) dataLines.push(line.slice(5).trim());
              }
              if (eventName === 'availability-changed' && dataLines.length) {
                try { onEvent(JSON.parse(dataLines.join('\n'))); } catch { onEvent({}); }
              }
              split = buffer.indexOf('\n\n');
            }
          }
        } catch {
          if (controller.signal.aborted) return;
        }
        onStatus(false);
        await wait(3000); // brief pause, then reconnect automatically
      }
    })();
    return () => controller.abort();
  },
  recommendation() { return request('/api/parking/recommendation'); },
  prediction() { return request('/api/parking/prediction'); },
  greenSummary() { return request('/api/green/summary'); },
  chargers() { return request('/api/chargers'); },
  chargingEstimate(chargerCode, minutes) {
    return request(`/api/charging/estimate?chargerCode=${encodeURIComponent(chargerCode)}&minutes=${minutes}`);
  },
  myChargingSessions() { return request('/api/charging/my'); },
  chargingAction(bookingId, action) {
    return request(`/api/charging/${bookingId}/${action}`, { method: 'POST' }, 10000);
  },
  createBooking(payload) {
    return request('/api/bookings', { method: 'POST', body: JSON.stringify(payload) }, 10000);
  },
  myBookings() { return request('/api/bookings/my'); },
  bookingAction(serverId, action) {
    return request(`/api/bookings/${serverId}/${action}`, { method: 'POST' }, 10000);
  },
  payBooking(bookingId, method) {
    return request('/api/payments', {
      method: 'POST', body: JSON.stringify({ bookingId, method })
    }, 10000);
  },
  myPayments() { return request('/api/payments/my'); },
  notifications() { return request('/api/notifications/my'); },
  markAllNotificationsRead() {
    return request('/api/notifications/read-all', { method: 'POST' });
  },
  reportChargerFault(chargerCode, payload) {
    return request(`/api/chargers/${encodeURIComponent(chargerCode)}/fault-reports`,
      { method: 'POST', body: JSON.stringify(payload) }, 10000);
  },
  myFaultReports() { return request('/api/chargers/fault-reports/my'); },
  joinWaitlist(slotCode) {
    return request(`/api/waitlist/${encodeURIComponent(slotCode)}`, { method: 'POST' }, 10000);
  },
  myWaitlist() { return request('/api/waitlist/my'); },
  leaveWaitlist(id) {
    return request(`/api/waitlist/${id}/leave`, { method: 'POST' }, 10000);
  },
  adminFaultReports() { return request('/api/admin/fault-reports'); },
  resolveFaultReport(id, note) {
    return request(`/api/admin/fault-reports/${id}/resolve`,
      { method: 'POST', body: JSON.stringify({ note }) }, 10000);
  },
  adminSummary() { return request('/api/admin/summary'); },
  logout() {
    localStorage.removeItem('campuspark-token');
  },
  hasToken() {
    return Boolean(localStorage.getItem('campuspark-token'));
  }
};
