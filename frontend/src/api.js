const API_BASE = import.meta.env.VITE_API_BASE || 'http://localhost:8080';

async function request(path, options = {}, timeoutMs = 1400) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const token = localStorage.getItem('campuspark-token');
    const response = await fetch(`${API_BASE}${path}`, {
      ...options,
      signal: controller.signal,
      headers: {
        'Content-Type': 'application/json',
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...(options.headers || {})
      }
    });
    if (!response.ok) throw new Error(`API ${response.status}`);
    return response.status === 204 ? null : await response.json();
  } finally {
    clearTimeout(timer);
  }
}

/**
 * Small API client. Every call tries the Spring Boot backend first and
 * resolves to `null` when it is unreachable, so the UI can fall back to
 * the built-in demo data and still demo perfectly standalone.
 */
export const api = {
  async login(campusId, password) {
    try {
      const result = await request('/api/auth/login', {
        method: 'POST',
        body: JSON.stringify({ campusId, password })
      });
      if (result?.token) localStorage.setItem('campuspark-token', result.token);
      return result;
    } catch {
      return null;
    }
  },
  async zones() {
    try { return await request('/api/parking/zones'); } catch { return null; }
  },
  async chargers() {
    try { return await request('/api/chargers'); } catch { return null; }
  },
  async createBooking(payload) {
    try {
      return await request('/api/bookings', { method: 'POST', body: JSON.stringify(payload) }, 3000);
    } catch { return null; }
  },
  async myBookings() {
    try { return await request('/api/bookings/my'); } catch { return null; }
  },
  async notifications() {
    try { return await request('/api/notifications/my'); } catch { return null; }
  },
  async adminSummary() {
    try { return await request('/api/admin/summary'); } catch { return null; }
  },
  logout() {
    localStorage.removeItem('campuspark-token');
  }
};
