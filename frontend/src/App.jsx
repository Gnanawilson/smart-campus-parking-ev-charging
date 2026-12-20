import { useEffect, useMemo, useState } from 'react';
import { api } from './api.js';
import {
  adminStats, demoChargers, demoUsers, demoZones,
  initialBookings, initialNotifications, leaderboard
} from './demoData.js';

const money = (n) => `₹${Number(n).toLocaleString('en-IN')}`;
const today = () => new Date().toISOString().slice(0, 10);

function roleFromId(id) {
  const upper = id.trim().toUpperCase();
  if (upper.startsWith('STU-')) return 'STUDENT';
  if (upper.startsWith('STF-')) return 'STAFF';
  if (upper.startsWith('ADM-')) return 'ADMIN';
  return null;
}

function zoneStats(zone) {
  const total = zone.slots.length;
  const available = zone.slots.filter((s) => s.status === 'AVAILABLE').length;
  const occupied = zone.slots.filter((s) => s.status === 'OCCUPIED').length;
  const booked = zone.slots.filter((s) => s.status === 'BOOKED').length;
  return { total, available, occupied, booked, occupancy: Math.round(((occupied + booked) / total) * 100) };
}

function QrPass({ value }) {
  const cells = useMemo(() => {
    let seed = 0;
    for (const ch of value) seed = (seed * 31 + ch.charCodeAt(0)) >>> 0;
    return Array.from({ length: 81 }, (_, i) => {
      seed = (seed * 1103515245 + 12345) >>> 0;
      const corner = (i < 27 && i % 9 < 3) || (i < 27 && i % 9 > 5) || (i > 53 && i % 9 < 3);
      return corner || seed % 3 !== 0;
    });
  }, [value]);
  return (
    <div className="qr" aria-label={`QR pass ${value}`}>
      {cells.map((on, i) => <span key={i} className={on ? 'on' : ''} />)}
    </div>
  );
}

export default function App() {
  const [user, setUser] = useState(null);
  const [view, setView] = useState('home');
  const [zones, setZones] = useState(demoZones);
  const [chargers, setChargers] = useState(demoChargers);
  const [bookings, setBookings] = useState(initialBookings);
  const [notifications, setNotifications] = useState(initialNotifications);
  const [zoneId, setZoneId] = useState(1);
  const [selectedSlot, setSelectedSlot] = useState(null);
  const [selectedCharger, setSelectedCharger] = useState(null);
  const [bundle, setBundle] = useState(true);
  const [date, setDate] = useState(today());
  const [startTime, setStartTime] = useState('09:00');
  const [duration, setDuration] = useState(4);
  const [onlyAvailable, setOnlyAvailable] = useState(false);
  const [toast, setToast] = useState('');
  const [backendLive, setBackendLive] = useState(false);
  const [updatedAt, setUpdatedAt] = useState(new Date());

  const zone = zones.find((z) => z.id === zoneId) || zones[0];
  const totals = useMemo(() => zones.reduce((acc, z) => {
    const s = zoneStats(z);
    return { total: acc.total + s.total, available: acc.available + s.available, occupied: acc.occupied + s.occupied };
  }, { total: 0, available: 0, occupied: 0 }), [zones]);
  const unread = notifications.filter((n) => !n.read).length;
  const isPeak = Number(startTime.slice(0, 2)) >= 9 && Number(startTime.slice(0, 2)) < 11;
  const isSolar = Number(startTime.slice(0, 2)) >= 11 && Number(startTime.slice(0, 2)) < 15;

  useEffect(() => {
    if (!toast) return undefined;
    const t = setTimeout(() => setToast(''), 4200);
    return () => clearTimeout(t);
  }, [toast]);

  // Simulated live feed when the backend is not connected: a vehicle
  // arrives or leaves every ~25 seconds so availability visibly moves.
  useEffect(() => {
    if (!user || backendLive) return undefined;
    const timer = setInterval(() => {
      setZones((prev) => {
        const next = prev.map((z) => ({ ...z, slots: z.slots.map((s) => ({ ...s })) }));
        const z = next[Math.floor(Math.random() * next.length)];
        const candidates = z.slots.filter((s) => s.status === 'AVAILABLE' || s.status === 'OCCUPIED');
        const slot = candidates[Math.floor(Math.random() * candidates.length)];
        if (slot) slot.status = slot.status === 'AVAILABLE' ? 'OCCUPIED' : 'AVAILABLE';
        return next;
      });
      setUpdatedAt(new Date());
    }, 25000);
    return () => clearInterval(timer);
  }, [user, backendLive]);

  async function handleLogin(campusId, password) {
    const id = campusId.trim().toUpperCase();
    const role = roleFromId(id);
    if (!role) {
      setToast('Use a valid campus ID: STU-…, STF-… or ADM-…');
      return;
    }
    const result = await api.login(id, password);
    if (result?.user) {
      setBackendLive(true);
      setUser({
        campusId: result.user.campusId, name: result.user.fullName, role: result.user.role,
        department: result.user.department || '', vehicle: result.user.vehicle || '—',
        greenPoints: result.user.greenPoints ?? 0, wallet: 500
      });
      const [remoteZones, remoteChargers] = await Promise.all([api.zones(), api.chargers()]);
      if (Array.isArray(remoteZones) && remoteZones.length) {
        setZones(remoteZones.map((z, i) => ({
          ...demoZones[i % demoZones.length], ...z,
          slots: (z.slots || []).map((s) => ({ ...s, id: s.code }))
        })));
      }
      if (Array.isArray(remoteChargers) && remoteChargers.length) setChargers(remoteChargers);
    } else {
      setBackendLive(false);
      setUser(demoUsers[id] || {
        campusId: id, name: role === 'ADMIN' ? 'Campus Admin' : 'Campus User', role,
        department: role === 'STAFF' ? 'Faculty' : 'Student', vehicle: 'TN-38-EV-2026 · EV car',
        greenPoints: 120, wallet: 500
      });
    }
    setView(role === 'ADMIN' ? 'admin' : 'home');
    setToast(`Welcome back, ${id}`);
  }

  function notify(title, message, tone = 'green') {
    setNotifications((prev) => [{ id: Date.now(), title, message, time: 'Just now', read: false, tone }, ...prev]);
  }

  async function confirmParking() {
    if (!selectedSlot) return;
    const rate = isPeak ? zone.peakRate : zone.hourlyRate;
    const bundleCharger = bundle ? chargers.find((c) => c.zone === zone.name && c.status === 'AVAILABLE') : null;
    const chargeKwh = bundleCharger ? Math.min(28, bundleCharger.powerKw * duration * 0.45) : 0;
    const amount = Math.round(rate * duration + (bundleCharger ? chargeKwh * bundleCharger.pricePerKwh : 0));
    const id = `BKG-${1043 + bookings.length}`;
    const booking = {
      id, type: bundleCharger ? 'BUNDLE' : 'PARKING',
      title: `${zone.name} · Slot ${selectedSlot.code}${bundleCharger ? ` + ${bundleCharger.code}` : ''}`,
      date: date === today() ? 'Today' : date, time: `${startTime} · ${duration} hr`,
      status: 'CONFIRMED', amount, qr: `CP-${id}-${selectedSlot.code}`,
      detail: bundleCharger
        ? `Park + Charge bundle · est. ${chargeKwh.toFixed(1)} kWh by departure${isSolar ? ' · solar hours, +60 Green Points' : ''}`
        : `${money(rate)}/hr${isPeak ? ' peak rate' : ''} · free cancellation up to 30 min before`
    };
    await api.createBooking({
      type: booking.type, slotCode: selectedSlot.code,
      chargerCode: bundleCharger?.code || null,
      startTime: `${date}T${startTime}:00`, durationHours: duration
    });
    setZones((prev) => prev.map((z) => z.id !== zone.id ? z : {
      ...z, slots: z.slots.map((s) => s.code === selectedSlot.code ? { ...s, status: 'BOOKED' } : s)
    }));
    if (bundleCharger) {
      setChargers((prev) => prev.map((c) => c.id === bundleCharger.id ? { ...c, status: 'BOOKED' } : c));
    }
    setBookings((prev) => [booking, ...prev]);
    notify('Booking confirmed', `${booking.title} is reserved for ${booking.time}. Show the QR pass at the gate.`);
    setSelectedSlot(null);
    setView('bookings');
    setToast(`Booked ${selectedSlot.code} · ${money(amount)}`);
  }

  async function confirmCharging() {
    if (!selectedCharger) return;
    const kwh = Math.min(40, selectedCharger.powerKw * duration * 0.8);
    const amount = Math.round(kwh * selectedCharger.pricePerKwh);
    const points = isSolar ? 60 : 25;
    const id = `BKG-${1043 + bookings.length}`;
    const booking = {
      id, type: 'EV', title: `${selectedCharger.code} · ${selectedCharger.connector} charger`,
      date: date === today() ? 'Today' : date, time: `${startTime} · ${duration} hr`,
      status: 'CONFIRMED', amount, qr: `CP-${id}-${selectedCharger.code}`,
      detail: `Est. ${kwh.toFixed(1)} kWh · +${points} Green Points${isSolar ? ' (solar hours)' : ''}`
    };
    await api.createBooking({
      type: 'EV', chargerCode: selectedCharger.code,
      startTime: `${date}T${startTime}:00`, durationHours: duration
    });
    setChargers((prev) => prev.map((c) => c.id === selectedCharger.id ? { ...c, status: 'BOOKED' } : c));
    setBookings((prev) => [booking, ...prev]);
    setUser((prev) => ({ ...prev, greenPoints: prev.greenPoints + points }));
    notify('Charger booked', `${selectedCharger.code} at ${selectedCharger.zone} is reserved. You will earn ${points} Green Points.`);
    setSelectedCharger(null);
    setView('bookings');
    setToast(`Charger ${selectedCharger.code} booked · ${money(amount)}`);
  }

  function updateBooking(id, status, message) {
    setBookings((prev) => prev.map((b) => b.id === id ? { ...b, status } : b));
    if (message) notify('Booking update', message, 'blue');
    setToast(message || `Booking ${status.toLowerCase()}`);
  }

  if (!user) return <Login onLogin={handleLogin} toast={toast} />;

  const tabs = [
    ['home', 'Home'], ['parking', 'Parking'], ['ev', 'EV Charge'],
    ['bookings', 'My Bookings'], ['alerts', `Alerts${unread ? ` (${unread})` : ''}`],
    ...(user.role === 'ADMIN' ? [['admin', 'Admin']] : [])
  ];

  return (
    <div className="shell">
      <header className="topbar">
        <div className="brand"><span className="brand-mark">P</span><div><strong>CampusPark EV</strong><small>Smart parking · EV charging</small></div></div>
        <div className="user-chip">
          <div><strong>{user.name}</strong><small>{user.campusId} · {user.role}</small></div>
          <button className="ghost" onClick={() => { api.logout(); setUser(null); }}>Logout</button>
        </div>
      </header>

      <nav className="tabs" aria-label="Main">
        {tabs.map(([key, label]) => (
          <button key={key} className={view === key ? 'active' : ''} onClick={() => setView(key)}>{label}</button>
        ))}
      </nav>

      <main>
        {view === 'home' && (
          <Home user={user} zones={zones} chargers={chargers} totals={totals} backendLive={backendLive}
            go={(v, zid) => { if (zid) setZoneId(zid); setView(v); }} />
        )}

        {view === 'parking' && (
          <section>
            <div className="section-head">
              <div><h1>Live parking availability</h1><p><span className="live-dot" /> Live · updated {updatedAt.toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit' })} · {totals.available} of {totals.total} slots free</p></div>
              <label className="toggle"><input type="checkbox" checked={onlyAvailable} onChange={(e) => setOnlyAvailable(e.target.checked)} /> Available only</label>
            </div>
            <div className="zone-tabs">
              {zones.map((z) => {
                const s = zoneStats(z);
                return (
                  <button key={z.id} className={z.id === zone.id ? 'active' : ''} onClick={() => { setZoneId(z.id); setSelectedSlot(null); }}>
                    <strong>{z.name}</strong><small>{s.available} free · {s.occupancy}% full</small>
                  </button>
                );
              })}
            </div>
            <div className="card">
              <div className="zone-meta">
                <div><h2>{zone.name}</h2><p>{zone.description} · {zone.distance}</p></div>
                <div className="rate">{money(zone.hourlyRate)}/hr<small>peak {money(zone.peakRate)}/hr · predicted {zone.predictedFull}% full in 1 hr</small></div>
              </div>
              <div className="legend">
                <span><i className="sw available" />Available</span><span><i className="sw booked" />Booked</span>
                <span><i className="sw occupied" />Occupied</span><span><i className="sw maintenance" />Maintenance</span>
                <span>EV = charging bay</span>
              </div>
              <div className="slot-grid">
                {zone.slots.filter((s) => !onlyAvailable || s.status === 'AVAILABLE').map((slot) => (
                  <button key={slot.code} disabled={slot.status !== 'AVAILABLE'}
                    className={`slot ${slot.status.toLowerCase()} ${selectedSlot?.code === slot.code ? 'selected' : ''}`}
                    onClick={() => setSelectedSlot(slot)}>
                    <strong>{slot.code}</strong><small>{slot.type === 'EV' ? 'EV bay' : slot.type === 'ACCESSIBLE' ? 'Accessible' : slot.status}</small>
                  </button>
                ))}
              </div>
              <p className="hint">Smart pick for you: <strong>{zone.slots.find((s) => s.status === 'AVAILABLE' && s.type === 'EV')?.code || zone.slots.find((s) => s.status === 'AVAILABLE')?.code}</strong> — closest free {zone.name} bay for your EV, about {zone.distance} from your block.</p>
            </div>
            {selectedSlot && (
              <BookingSheet title={`Book slot ${selectedSlot.code} · ${zone.name}`}
                date={date} setDate={setDate} startTime={startTime} setStartTime={setStartTime}
                duration={duration} setDuration={setDuration} isPeak={isPeak} isSolar={isSolar}
                extra={(
                  <label className="bundle">
                    <input type="checkbox" checked={bundle} onChange={(e) => setBundle(e.target.checked)} />
                    <span><strong>Park + Charge bundle</strong><small>Add the free {zone.name} EV charger and charge while you park. We suggest finishing by departure time{isSolar ? ' — solar hours, best Green Points' : ''}.</small></span>
                  </label>
                )}
                price={Math.round((isPeak ? zone.peakRate : zone.hourlyRate) * duration)}
                priceNote={bundle ? '+ charging by kWh used' : undefined}
                onConfirm={confirmParking} onClose={() => setSelectedSlot(null)} />
            )}
          </section>
        )}

        {view === 'ev' && (
          <section>
            <div className="section-head"><div><h1>EV chargers</h1><p>{chargers.filter((c) => c.status === 'AVAILABLE').length} chargers free now · solar-hour charging (11 AM–3 PM) earns double Green Points</p></div></div>
            <div className="charger-grid">
              {chargers.map((charger) => (
                <article className="card charger" key={charger.id}>
                  <div className="charger-head"><strong>{charger.code}</strong><span className={`pill ${charger.status.toLowerCase()}`}>{charger.status}</span></div>
                  <p>{charger.zone} · {charger.connector} · {charger.powerKw} kW</p>
                  <p className="muted">{money(charger.pricePerKwh)}/kWh{charger.queue ? ` · ${charger.queue} in queue` : ''}</p>
                  {charger.status === 'CHARGING' && (
                    <><div className="progress"><span style={{ width: `${charger.battery}%` }} /></div>
                    <small>{charger.battery}% charged · about {charger.minutesLeft} min left</small></>
                  )}
                  {charger.status === 'MAINTENANCE' && <small>Fault reported · technician assigned</small>}
                  <button className="primary" disabled={charger.status !== 'AVAILABLE'} onClick={() => setSelectedCharger(charger)}>
                    {charger.status === 'AVAILABLE' ? 'Book charger' : charger.status === 'MAINTENANCE' ? 'Under maintenance' : 'Join waitlist'}
                  </button>
                </article>
              ))}
            </div>
            {selectedCharger && (
              <BookingSheet title={`Book ${selectedCharger.code} · ${selectedCharger.zone}`}
                date={date} setDate={setDate} startTime={startTime} setStartTime={setStartTime}
                duration={duration} setDuration={setDuration} isPeak={isPeak} isSolar={isSolar}
                extra={<p className="hint">Estimated charge: <strong>{Math.min(40, selectedCharger.powerKw * duration * 0.8).toFixed(1)} kWh</strong> at {money(selectedCharger.pricePerKwh)}/kWh · +{isSolar ? 60 : 25} Green Points</p>}
                price={Math.round(Math.min(40, selectedCharger.powerKw * duration * 0.8) * selectedCharger.pricePerKwh)}
                onConfirm={confirmCharging} onClose={() => setSelectedCharger(null)} />
            )}
          </section>
        )}

        {view === 'bookings' && (
          <section>
            <div className="section-head"><div><h1>My bookings</h1><p>Wallet balance {money(user.wallet)} · show the QR pass at the gate</p></div></div>
            <div className="booking-list">
              {bookings.map((booking) => (
                <article className="card booking" key={booking.id}>
                  <QrPass value={booking.qr} />
                  <div className="booking-main">
                    <div className="charger-head"><strong>{booking.title}</strong><span className={`pill ${booking.status.toLowerCase()}`}>{booking.status}</span></div>
                    <p>{booking.id} · {booking.date} · {booking.time} · {money(booking.amount)}</p>
                    {booking.detail && <p className="muted">{booking.detail}</p>}
                    <div className="actions">
                      {booking.status === 'CONFIRMED' && <button className="primary small" onClick={() => updateBooking(booking.id, 'ACTIVE', `Checked in for ${booking.title}.`)}>Check in</button>}
                      {booking.status === 'ACTIVE' && <button className="primary small" onClick={() => updateBooking(booking.id, 'COMPLETED', `Checked out of ${booking.title}. Receipt sent.`)}>Check out</button>}
                      {['CONFIRMED', 'ACTIVE'].includes(booking.status) && <button className="ghost small" onClick={() => updateBooking(booking.id, 'CANCELLED', `${booking.title} cancelled and released to the waitlist.`)}>Cancel</button>}
                    </div>
                  </div>
                </article>
              ))}
            </div>
          </section>
        )}

        {view === 'alerts' && (
          <section>
            <div className="section-head">
              <div><h1>Notifications</h1><p>{unread} unread</p></div>
              <button className="ghost" onClick={() => setNotifications((prev) => prev.map((n) => ({ ...n, read: true })))}>Mark all read</button>
            </div>
            <div className="booking-list">
              {notifications.map((n) => (
                <article className={`card notice ${n.read ? '' : 'unread'}`} key={n.id}>
                  <span className={`notice-dot ${n.tone}`} />
                  <div><strong>{n.title}</strong><p>{n.message}</p><small>{n.time}</small></div>
                </article>
              ))}
            </div>
          </section>
        )}

        {view === 'admin' && user.role === 'ADMIN' && <Admin zones={zones} chargers={chargers} totals={totals} />}
      </main>

      <footer>CampusPark EV · Final year project · {backendLive ? 'Connected to Spring Boot backend' : 'Demo mode — start the backend on :8080 for live data'}</footer>
      {toast && <div className="toast" role="status">{toast}</div>}
    </div>
  );
}

function Login({ onLogin, toast }) {
  const [campusId, setCampusId] = useState('STU-2026-001');
  const [password, setPassword] = useState('demo123');
  const role = roleFromId(campusId);
  return (
    <div className="login-page">
      <section className="login-hero">
        <span className="brand-mark large">P</span>
        <h1>CampusPark EV</h1>
        <p>Live parking availability, slot booking and EV charging for students, staff and admin — one campus, zero circling for a space.</p>
        <ul>
          <li>Park + Charge bundle booking</li>
          <li>QR gate pass and overstay protection</li>
          <li>Green Points for off-peak charging</li>
        </ul>
      </section>
      <form className="card login-card" onSubmit={(e) => { e.preventDefault(); onLogin(campusId, password); }}>
        <h2>Login with your campus ID</h2>
        <label>Campus ID
          <input value={campusId} onChange={(e) => setCampusId(e.target.value)} placeholder="STU-2026-001" autoComplete="username" />
        </label>
        {role && <p className="role-note">Detected role: <strong>{role}</strong></p>}
        <label>Password
          <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" />
        </label>
        <button className="primary big" type="submit">Login</button>
        <div className="demo-ids">
          <span>Demo accounts (password demo123):</span>
          {Object.keys(demoUsers).map((id) => (
            <button type="button" key={id} onClick={() => setCampusId(id)}>{id}</button>
          ))}
        </div>
      </form>
      {toast && <div className="toast" role="status">{toast}</div>}
    </div>
  );
}

function Home({ user, zones, chargers, totals, backendLive, go }) {
  const freeChargers = chargers.filter((c) => c.status === 'AVAILABLE').length;
  return (
    <section>
      <div className="hero card">
        <div>
          <h1>Good day, {user.name.split(' ')[0]}</h1>
          <p>{user.department} · {user.vehicle}</p>
          <p><span className="live-dot" /> {totals.available} parking slots and {freeChargers} EV chargers free right now{backendLive ? ' · backend connected' : ' · demo data'}</p>
          <div className="actions">
            <button className="primary" onClick={() => go('parking', 1)}>Book a slot</button>
            <button className="ghost light" onClick={() => go('ev')}>Book EV charging</button>
          </div>
        </div>
        <div className="points">
          <small>Green Points</small><strong>{user.greenPoints}</strong>
          <span>Rank #4 on campus · 182 kg CO₂ saved this semester</span>
        </div>
      </div>

      <div className="bundle-banner card">
        <div><h2>Park + Charge bundle</h2><p>Reserve a Block A EV bay and charger together. Tell us your departure time and we schedule charging for the cheapest, greenest window.</p></div>
        <button className="primary" onClick={() => go('parking', 1)}>Try the bundle</button>
      </div>

      <h2 className="subhead">Zones right now</h2>
      <div className="zone-grid">
        {zones.map((zone) => {
          const s = zoneStats(zone);
          return (
            <button className="card zone-card" key={zone.id} onClick={() => go('parking', zone.id)}>
              <div className="charger-head"><strong>{zone.name}</strong><span className="pill available">{s.available} free</span></div>
              <p>{zone.description}</p>
              <div className="progress"><span style={{ width: `${s.occupancy}%` }} /></div>
              <small>{s.occupancy}% full · predicted {zone.predictedFull}% in 1 hr · {money(zone.hourlyRate)}/hr</small>
            </button>
          );
        })}
      </div>

      <div className="two-col">
        <div className="card">
          <h2>Green Points leaderboard</h2>
          {leaderboard.map((row, i) => (
            <div className="leader-row" key={row.id}><span>#{i + 1} {row.name}</span><strong>{row.points} pts</strong></div>
          ))}
        </div>
        <div className="card">
          <h2>Smart recommendation</h2>
          <p>For your 9 AM CSE lab, <strong>Block A slot A-02</strong> is the best pick: EV bay, 120 m walk, and charging finishes before your 1 PM departure.</p>
          <p className="muted">Library is cheaper after 11 AM if you can walk a little further.</p>
          <button className="primary" onClick={() => go('parking', 1)}>See Block A slots</button>
        </div>
      </div>
    </section>
  );
}

function BookingSheet({ title, date, setDate, startTime, setStartTime, duration, setDuration, isPeak, isSolar, extra, price, priceNote, onConfirm, onClose }) {
  return (
    <div className="card sheet">
      <div className="charger-head"><h2>{title}</h2><button className="ghost small" onClick={onClose}>Close</button></div>
      <div className="form-grid">
        <label>Date<input type="date" value={date} onChange={(e) => setDate(e.target.value)} /></label>
        <label>Start time
          <select value={startTime} onChange={(e) => setStartTime(e.target.value)}>
            {['07:00', '08:00', '09:00', '10:00', '11:00', '12:00', '13:00', '14:00', '15:00', '16:00', '17:00'].map((t) => <option key={t}>{t}</option>)}
          </select>
        </label>
        <label>Duration
          <select value={duration} onChange={(e) => setDuration(Number(e.target.value))}>
            {[1, 2, 3, 4, 6, 8].map((h) => <option key={h} value={h}>{h} hour{h > 1 ? 's' : ''}</option>)}
          </select>
        </label>
      </div>
      {isPeak && <p className="hint amber">Peak hours (9–11 AM): dynamic peak pricing applies. Starting at 11 AM is cheaper and earns solar Green Points.</p>}
      {isSolar && <p className="hint green">Solar hours: charging now uses campus solar power and earns double Green Points.</p>}
      {extra}
      <div className="sheet-foot">
        <div><small>Estimated total</small><strong>{money(price)}{priceNote ? <span> {priceNote}</span> : null}</strong></div>
        <button className="primary big" onClick={onConfirm}>Confirm & pay</button>
      </div>
      <p className="muted">No-show protection: if you do not check in within 15 minutes, the booking is released to the waitlist automatically.</p>
    </div>
  );
}

function Admin({ zones, chargers, totals }) {
  const occupancy = Math.round(((totals.total - totals.available) / totals.total) * 100);
  return (
    <section>
      <div className="section-head"><div><h1>Admin dashboard</h1><p>Campus occupancy, revenue and charging at a glance</p></div></div>
      <div className="stat-grid">
        <div className="card stat"><small>Occupancy now</small><strong>{occupancy}%</strong><span>{totals.available} of {totals.total} slots free</span></div>
        <div className="card stat"><small>Revenue today</small><strong>{money(adminStats.revenueToday)}</strong><span>{adminStats.bookingsToday} bookings</span></div>
        <div className="card stat"><small>EV sessions today</small><strong>{adminStats.chargingSessions}</strong><span>{adminStats.energyKwh} kWh delivered</span></div>
        <div className="card stat"><small>Chargers available</small><strong>{chargers.filter((c) => c.status === 'AVAILABLE').length}/{chargers.length}</strong><span>1 under maintenance</span></div>
      </div>
      <div className="two-col">
        <div className="card">
          <h2>Occupancy by zone</h2>
          {zones.map((zone) => {
            const s = zoneStats(zone);
            return (
              <div key={zone.id} className="admin-zone">
                <div className="charger-head"><span>{zone.name}</span><strong>{s.occupancy}%</strong></div>
                <div className="progress"><span style={{ width: `${s.occupancy}%` }} /></div>
                <small>{s.available} free · {s.occupied} occupied · {s.booked} booked</small>
              </div>
            );
          })}
        </div>
        <div className="card">
          <h2>Peak hours today</h2>
          <div className="bars">
            {adminStats.peakHours.map((h) => (
              <div className="bar-wrap" key={h.label}><span className="bar" style={{ height: `${h.value}%` }} title={`${h.label}: ${h.value}%`} /><small>{h.label}</small></div>
            ))}
          </div>
          <p className="muted">Peak is 9–10 AM at 92% occupancy. Dynamic pricing is active for Block A and Block B.</p>
        </div>
      </div>
      <div className="card">
        <h2>Charger status</h2>
        {chargers.map((c) => (
          <div className="leader-row" key={c.id}><span>{c.code} · {c.zone} · {c.powerKw} kW</span><span className={`pill ${c.status.toLowerCase()}`}>{c.status}</span></div>
        ))}
      </div>
    </section>
  );
}
