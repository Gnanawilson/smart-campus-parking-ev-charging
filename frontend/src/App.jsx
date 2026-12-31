import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { api, ApiError } from './api.js';
import {
  adminStats, demoChargers, demoUsers, demoZones,
  initialBookings, initialNotifications, initialPayments, leaderboard
} from './demoData.js';

const money = (n) => `₹${Number(n || 0).toLocaleString('en-IN')}`;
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
  return { total, available, occupied, booked, occupancy: total ? Math.round(((occupied + booked) / total) * 100) : 0 };
}

/**
 * Demo-mode mirror of the backend PredictionService model (same formula):
 * predicted free = free now + expected departures - expected arrivals,
 * where arrivals follow a time-of-day peak factor (1.0 at 9 AM).
 * In LIVE mode the prediction always comes from GET /api/parking/prediction.
 */
const peakFactor = (hour) => ({
  6: 0.35, 7: 0.55, 8: 0.85, 9: 1.0, 10: 0.95, 11: 0.75, 12: 0.6,
  13: 0.55, 14: 0.6, 15: 0.7, 16: 0.85, 17: 0.65, 18: 0.45
}[hour] ?? 0.25);
const departureRate = (hour) => (hour >= 9 && hour < 11 ? 0.12
  : (hour >= 12 && hour < 14) || (hour >= 16 && hour < 18) ? 0.35 : 0.22);
const hourLabel = (hour) => `${hour % 12 === 0 ? 12 : hour % 12} ${hour < 12 ? 'AM' : 'PM'}`;

function localPrediction(zones, now = new Date()) {
  const nextHour = (now.getHours() + 1) % 24;
  return {
    nextHourLabel: hourLabel(nextHour),
    modelNote: 'Estimate from current occupancy + time-of-day peak factor: free now + expected departures - expected arrivals.',
    zones: zones.map((zone) => {
      const stats = zoneStats(zone);
      const maintenance = zone.slots.filter((slot) => slot.status === 'MAINTENANCE').length;
      const usable = Math.max(0, stats.total - maintenance);
      const departures = Math.round(stats.occupied * departureRate(nextHour) + stats.booked * 0.05);
      const arrivals = Math.round(usable * 0.2 * peakFactor(nextHour));
      const predictedFree = Math.max(0, Math.min(usable, stats.available + departures - arrivals));
      const trend = predictedFree > stats.available + 1 ? 'EASING'
        : predictedFree < stats.available - 1 ? 'FILLING' : 'STABLE';
      const reason = trend === 'FILLING'
        ? `${hourLabel(nextHour)} is a busy arrival time, so about ${arrivals} vehicles are expected in and only ${departures} out.`
        : trend === 'EASING'
          ? `More vehicles leave than arrive around ${hourLabel(nextHour)} (about ${departures} out, ${arrivals} in), so slots should free up.`
          : `Arrivals (about ${arrivals}) and departures (about ${departures}) roughly balance around ${hourLabel(nextHour)}.`;
      return {
        zoneId: zone.id, zoneCode: zone.code, zoneName: zone.name,
        totalSlots: stats.total, availableNow: stats.available,
        predictedFreeNextHour: predictedFree,
        predictedOccupancyPercent: usable ? Math.round(((usable - predictedFree) / usable) * 100) : 100,
        trend,
        confidence: Math.abs(peakFactor(nextHour) - peakFactor(now.getHours())) >= 0.2 ? 'MEDIUM' : 'HIGH',
        reason
      };
    })
  };
}

/** Why a slot cannot be booked right now, in plain words for the map tap. */
function slotUnavailableReason(slot, zone) {
  const typeNote = slot.type === 'EV' ? ' (EV charging bay)'
    : slot.type === 'ACCESSIBLE' ? ' (accessible bay)'
    : slot.type === 'STAFF_RESERVED' ? ' (staff bay)' : '';
  if (slot.status === 'BOOKED') return `Slot ${slot.code}${typeNote} in ${zone.name} is already booked by another user. Pick a green slot to book.`;
  if (slot.status === 'OCCUPIED') return `Slot ${slot.code}${typeNote} in ${zone.name} is occupied — a vehicle is parked there now. Pick a green slot to book.`;
  if (slot.status === 'MAINTENANCE') return `Slot ${slot.code}${typeNote} in ${zone.name} is under maintenance and cannot be booked. Pick a green slot to book.`;
  return `Slot ${slot.code} in ${zone.name} is not available right now.`;
}

const greenLevel = (points) => (points >= 800 ? ['Platinum', points]
  : points >= 500 ? ['Gold', 800] : points >= 250 ? ['Silver', 500]
  : points >= 100 ? ['Bronze', 250] : ['Seed', 100]);

/**
 * Demo-mode Green summary (same shape as GET /api/green/summary).
 * CO2 saved is an estimate: completed-session kWh x 0.55 kg per kWh.
 */
function localGreenSummary(user, chargingSessions) {
  if (!user) return null;
  const rows = leaderboard.map((row) => (row.id === user.campusId
    ? { name: user.name, campusId: row.id, greenPoints: user.greenPoints, me: true }
    : { name: row.name, campusId: row.id, greenPoints: row.points, me: false }));
  if (!rows.some((row) => row.me)) {
    rows.push({ name: user.name, campusId: user.campusId, greenPoints: user.greenPoints, me: true });
  }
  rows.sort((a, b) => b.greenPoints - a.greenPoints);
  const energy = chargingSessions
    .filter((session) => session.status === 'COMPLETED')
    .reduce((sum, session) => sum + Number(session.energyKwh || 0), 0);
  const [level, nextLevelAt] = greenLevel(user.greenPoints);
  return {
    greenPoints: user.greenPoints, level, nextLevelAt,
    pointsToNextLevel: Math.max(0, nextLevelAt - user.greenPoints),
    rank: rows.findIndex((row) => row.me) + 1, totalRankedUsers: rows.length,
    energyChargedKwh: Math.round(energy * 100) / 100,
    co2SavedKg: Math.round(energy * 0.55 * 10) / 10,
    leaderboard: rows.slice(0, 5)
  };
}

// ---- Mapping backend DTOs into the shapes the UI renders ----
function mapZone(z) {
  return {
    ...z,
    hourlyRate: Number(z.hourlyRate),
    peakRate: Number(z.peakRate),
    slots: (z.slots || []).map((s) => ({ ...s, id: s.code }))
  };
}

function mapCharger(c) {
  return { ...c, pricePerKwh: Number(c.pricePerKwh) };
}

function formatDateTime(value) {
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return String(value || '');
  return d.toLocaleString('en-IN', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' });
}

function mapBooking(b) {
  const parts = [];
  if (b.zoneName) parts.push(b.zoneName);
  if (b.slotCode) parts.push(`Slot ${b.slotCode}`);
  if (b.chargerCode) parts.push(b.chargerCode);
  return {
    serverId: b.id,
    id: b.bookingCode,
    type: b.type,
    slotCode: b.slotCode || null,
    chargerCode: b.chargerCode || null,
    title: parts.join(' · ') || b.bookingCode,
    date: formatDateTime(b.startTime),
    time: `to ${formatDateTime(b.endTime)}`,
    status: b.status,
    amount: Number(b.amount),
    fineAmount: Number(b.fineAmount || 0),
    totalDue: Number(b.amount) + Number(b.fineAmount || 0),
    qr: b.qrCode,
    detail: Number(b.fineAmount) > 0
      ? `Overstay fine ${money(b.fineAmount)} added`
      : b.type === 'BUNDLE' ? 'Park + Charge bundle · confirmed by backend' : 'Confirmed by backend'
  };
}

function relativeTime(value) {
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return '';
  const mins = Math.max(0, Math.round((Date.now() - d.getTime()) / 60000));
  if (mins < 1) return 'Just now';
  if (mins < 60) return `${mins} min ago`;
  const hours = Math.round(mins / 60);
  if (hours < 24) return `${hours} hr ago`;
  return d.toLocaleDateString('en-IN', { day: 'numeric', month: 'short' });
}

function mapNotification(n) {
  const tone = n.type === 'PAYMENT' ? 'amber' : n.type === 'BOOKING' ? 'blue' : 'green';
  return { id: n.id, title: n.title, message: n.message, time: relativeTime(n.createdAt), read: n.read, tone };
}

function mapChargingSession(s) {
  return {
    id: s.id, bookingId: s.bookingId, bookingCode: s.bookingCode,
    chargerCode: s.chargerCode, zoneName: s.zoneName, status: s.status,
    startedAt: s.startedAt, endedAt: s.endedAt,
    elapsedMinutes: s.elapsedMinutes || 0,
    energyKwh: Number(s.energyKwh), cost: Number(s.cost),
    greenPointsEarned: s.greenPointsEarned || 0
  };
}

function mapPayment(p) {
  return {
    id: p.id, bookingId: p.bookingId, bookingCode: p.bookingCode,
    amount: Number(p.amount), fineAmount: Number(p.fineAmount || 0),
    method: p.method, status: p.status, transactionId: p.transactionId,
    paidAt: formatDateTime(p.paidAt)
  };
}

const PAYMENT_METHODS = [
  ['WALLET', 'Campus wallet (simulated)'], ['UPI', 'UPI (simulated)'],
  ['CARD', 'Card (simulated)'], ['RAZORPAY_TEST', 'Razorpay test mode']
];
const paymentMethodLabel = (method) =>
  (PAYMENT_METHODS.find(([v]) => v === method) || [method, method])[1];

const FAULT_TYPES = [
  ['NOT_CHARGING', 'Not charging'], ['CONNECTOR_DAMAGE', 'Connector / cable damage'],
  ['DISPLAY_ERROR', 'Display error'], ['PAYMENT_ISSUE', 'Payment issue'], ['OTHER', 'Other']
];
const faultLabel = (type) => (FAULT_TYPES.find(([v]) => v === type) || [type, type])[1];

function mapUser(u) {
  return {
    campusId: u.campusId, name: u.fullName, role: u.role,
    email: u.email || '', phone: u.phone || '',
    department: u.department || '', vehicle: u.vehicle || '—',
    vehicleNumber: u.vehicleNumber || '', vehicleModel: u.vehicleModel || '',
    fuelType: u.fuelType || 'PETROL', vehicleCategory: u.vehicleCategory || 'FOUR_WHEELER',
    accessiblePermit: !!u.accessiblePermit,
    greenPoints: u.greenPoints ?? 0, wallet: 500
  };
}

/**
 * Demo-mode mirror of the backend RecommendationService rules, run on the
 * built-in sample data only. In LIVE mode the recommendation always comes
 * from GET /api/parking/recommendation — never from this function.
 */
function localRecommendation(zones, chargers, user) {
  if (!user) return null;
  const electric = user.fuelType === 'EV' || user.fuelType === 'HYBRID';
  const category = user.vehicleNumber ? user.vehicleCategory : null;
  const basedOn = user.vehicleNumber
    ? `Based on your saved vehicle: ${user.vehicleNumber} (${user.fuelType}, ${category === 'TWO_WHEELER' ? 'two-wheeler' : 'four-wheeler'})`
    : 'No vehicle saved yet — add it in Profile and the pick will match your fuel type and vehicle size.';
  const scoreAll = (allowEvBayForNonEv) => {
    const scored = [];
    for (const zone of zones) {
      const stats = zoneStats(zone);
      const metres = parseInt(String(zone.distance).replace(/[^0-9]/g, ''), 10) || 0;
      const freeCharger = chargers.some((c) => c.zone === zone.name && c.status === 'AVAILABLE');
      for (const slot of zone.slots) {
        if (slot.status !== 'AVAILABLE') continue;
        if (slot.type === 'ACCESSIBLE' && !user.accessiblePermit) continue;
        if (slot.type === 'STAFF_RESERVED' && user.role === 'STUDENT') continue;
        if (slot.type === 'EV' && !electric && !allowEvBayForNonEv) continue;
        if (category && slot.vehicleCategory !== category) continue;
        let score = Math.max(0, 30 - metres / 25)
          + (stats.total ? (stats.available / stats.total) * 20 : 0)
          + Math.min(stats.available, 10)
          + Math.max(0, 15 - zone.hourlyRate / 2);
        const reasons = [];
        if (electric && slot.type === 'EV') { score += 20; reasons.push('EV bay for your electric vehicle'); }
        if (slot.type === 'ACCESSIBLE') { score += 15; reasons.push('accessible bay reserved for permit holders like you'); }
        if (electric && freeCharger) { score += 10; reasons.push('a charger is free in this zone, so Park + Charge works'); }
        reasons.push(`${zone.name} is ${zone.distance} away`);
        reasons.push(`${stats.available} of ${stats.total} slots free in ${zone.name} right now`);
        reasons.push(`${money(zone.hourlyRate)}/hr`);
        scored.push({ zone, slot, score, reasons, stats });
      }
    }
    return scored.sort((a, b) => b.score - a.score || a.slot.code.localeCompare(b.slot.code));
  };
  let scored = scoreAll(false);
  let relaxed = false;
  if (!scored.length && !electric) { scored = scoreAll(true); relaxed = scored.length > 0; }
  if (!scored.length) {
    return {
      available: false, basedOn, alternatives: [],
      reason: 'No suitable slot is free right now. Accessible bays are kept free for people who need them, so they are never recommended here. Please check again in a few minutes.'
    };
  }
  const toShape = ({ zone, slot, score, reasons, stats }, alternatives) => {
    const all = relaxed && slot.type === 'EV'
      ? ['only EV bays are free right now, so this is the fallback pick', ...reasons] : reasons;
    const joined = all.join(' · ');
    return {
      available: true, slotCode: slot.code, zoneId: zone.id, zoneName: zone.name,
      slotType: slot.type, distance: zone.distance, hourlyRate: zone.hourlyRate,
      zoneAvailableSlots: stats.available, zoneTotalSlots: stats.total,
      score: Math.round(score * 10) / 10,
      reason: `${joined.charAt(0).toUpperCase()}${joined.slice(1)}.`,
      reasons: all, basedOn, alternatives
    };
  };
  const alternatives = [];
  for (const candidate of scored.slice(1)) {
    if (alternatives.length >= 2) break;
    if (candidate.zone.id === scored[0].zone.id) continue;
    if (alternatives.some((a) => a.zoneId === candidate.zone.id)) continue;
    alternatives.push(toShape(candidate, []));
  }
  if (!alternatives.length && scored[1]) alternatives.push(toShape(scored[1], []));
  return toShape(scored[0], alternatives);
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
  // mode: 'live' = real backend data, 'demo' = built-in demo data (backend unreachable)
  const [mode, setMode] = useState(null);
  const [connected, setConnected] = useState(false);
  const [view, setView] = useState('home');
  const [zones, setZones] = useState(demoZones);
  const [chargers, setChargers] = useState(demoChargers);
  const [bookings, setBookings] = useState(initialBookings);
  const [chargingSessions, setChargingSessions] = useState([]);
  const [payments, setPayments] = useState(initialPayments);
  const [payTarget, setPayTarget] = useState(null);
  const [payMethod, setPayMethod] = useState('WALLET');
  const [notifications, setNotifications] = useState(initialNotifications);
  const [adminSummary, setAdminSummary] = useState(null);
  const [faultReports, setFaultReports] = useState([]);
  const [adminFaultReports, setAdminFaultReports] = useState([]);
  const [faultCharger, setFaultCharger] = useState(null);
  const [faultType, setFaultType] = useState('NOT_CHARGING');
  const [faultDescription, setFaultDescription] = useState('');
  const [zoneId, setZoneId] = useState(1);
  const [zoneFilter, setZoneFilter] = useState('ALL');
  const [liveRecommendation, setLiveRecommendation] = useState(null);
  const [livePrediction, setLivePrediction] = useState(null);
  const [greenSummary, setGreenSummary] = useState(null);
  // Wilson 31 Dec: Slot list first (default), Campus map next.
  const [parkingView, setParkingView] = useState('list');
  const [mapNotice, setMapNotice] = useState('');
  // Wilson 31 Dec: tapping a slot must give feedback where he can see it.
  // The notice is a floating card pinned to the bottom of the screen (no
  // scrolling to find it), the tapped bay gets a dark ring, and the seq
  // counter replays the slide-up/highlight animation on every tap.
  const [tappedSlotCode, setTappedSlotCode] = useState('');
  const [mapNoticeSeq, setMapNoticeSeq] = useState(0);
  const [waitlistEntries, setWaitlistEntries] = useState([]);
  const [waitlistCandidate, setWaitlistCandidate] = useState(null);
  const [selectedSlot, setSelectedSlot] = useState(null);
  const [selectedCharger, setSelectedCharger] = useState(null);
  const [bundle, setBundle] = useState(true);
  const [date, setDate] = useState(today());
  const [startTime, setStartTime] = useState('09:00');
  const [duration, setDuration] = useState(4);
  const [onlyAvailable, setOnlyAvailable] = useState(false);
  // Single feedback system (31 Dec UX audit): every action result is a
  // toast pinned to the TOP of the screen, stacked, colour-coded
  // (green success / red error / amber warning / blue info), with a close
  // button. Top placement means a toast can never hide behind the
  // bottom floating slot card again (Wilson's screenshot bug).
  const [toasts, setToasts] = useState([]);
  const [busy, setBusy] = useState(false);
  // Which exact action is running, so its button can say "Joining…" /
  // "Checking in…" instead of silently greying out.
  const [busyAction, setBusyAction] = useState('');
  const toastTimers = useRef({});
  const waitlistRef = useRef([]);
  const [updatedAt, setUpdatedAt] = useState(new Date());
  // True while the real-time availability stream (SSE) is connected.
  const [streamLive, setStreamLive] = useState(false);
  const userRef = useRef(null);
  userRef.current = user;
  const selectedSlotRef = useRef(null);
  selectedSlotRef.current = selectedSlot;

  const backendLive = mode === 'live' && connected;

  /**
   * Show one result toast at the top of the screen. Tone is inferred from
   * the wording when not given, so an error never looks like a success.
   * Passing the same key replaces that toast (e.g. "Joining…" -> result),
   * and identical messages never stack twice.
   */
  function showToast(message, tone, key) {
    if (!message) return;
    const inferred = tone || (
      /unreachable|NOT |failed|could not|connection lost/i.test(message) ? 'error'
      : /already|just taken|less than|not reachable|describe|valid campus/i.test(message) ? 'warn'
      : 'success');
    const id = key || `${Date.now()}-${Math.random()}`;
    setToasts((prev) => [...prev.filter((t) => t.id !== id && t.message !== message),
      { id, message, tone: inferred }].slice(-3));
    clearTimeout(toastTimers.current[id]);
    toastTimers.current[id] = setTimeout(
      () => setToasts((prev) => prev.filter((t) => t.id !== id)), 7000);
  }
  function dismissToast(id) {
    clearTimeout(toastTimers.current[id]);
    setToasts((prev) => prev.filter((t) => t.id !== id));
  }
  const zone = zones.find((z) => z.id === zoneId) || zones[0];
  const totals = useMemo(() => zones.reduce((acc, z) => {
    const s = zoneStats(z);
    return { total: acc.total + s.total, available: acc.available + s.available, occupied: acc.occupied + s.occupied };
  }, { total: 0, available: 0, occupied: 0 }), [zones]);
  const unread = notifications.filter((n) => !n.read).length;
  // LIVE: recommendation computed by the backend from live data.
  // DEMO: same rules on sample data, always labelled as demo in the UI.
  const recommendation = useMemo(
    () => (mode === 'live' ? liveRecommendation : localRecommendation(zones, chargers, user)),
    [mode, liveRecommendation, zones, chargers, user]
  );
  // LIVE: prediction + Green summary from the backend. DEMO: same model on
  // sample data, always labelled as demo in the UI.
  const prediction = mode === 'live' && livePrediction ? livePrediction : localPrediction(zones);
  const predictionSource = mode === 'live' && livePrediction
    ? '🟢 LIVE prediction from backend data'
    : mode === 'live' ? '🟢 Computed from live slots' : '🟡 DEMO estimate — start the backend for a live prediction';
  const green = mode === 'live' && greenSummary ? greenSummary : localGreenSummary(user, chargingSessions);
  const bookingZone = (selectedSlot && zones.find((z) => z.id === selectedSlot.zoneId)) || zone;
  const visibleZones = zoneFilter === 'ALL' ? zones : zones.filter((z) => z.id === zoneFilter);
  const isPeak = Number(startTime.slice(0, 2)) >= 9 && Number(startTime.slice(0, 2)) < 11;
  const isSolar = Number(startTime.slice(0, 2)) >= 11 && Number(startTime.slice(0, 2)) < 15;

  // Changing tab always starts at the top of the new page (no landing
  // mid-list after booking) and clears any stale floating slot card.
  useEffect(() => {
    window.scrollTo({ top: 0, behavior: 'smooth' });
    if (view !== 'parking') { setMapNotice(''); setWaitlistCandidate(null); setTappedSlotCode(''); }
  }, [view]);

  // Opening a sheet (pay / fault report) scrolls it into view — the user
  // tapped a button possibly far below where the sheet renders.
  useEffect(() => {
    if (payTarget) document.getElementById('pay-sheet')?.scrollIntoView({ behavior: 'smooth', block: 'center' });
  }, [payTarget]);
  useEffect(() => {
    if (faultCharger) document.getElementById('fault-sheet')?.scrollIntoView({ behavior: 'smooth', block: 'center' });
  }, [faultCharger]);

  /** Pull every live dataset from the backend and replace demo data with it. */
  const refreshLive = useCallback(async (role) => {
    const jobs = [
      ['zones', api.zones()],
      ['chargers', api.chargers()],
      ['bookings', api.myBookings()],
      ['charging', api.myChargingSessions()],
      ['payments', api.myPayments()],
      ['notifications', api.notifications()],
      ['me', api.me()],
      ['recommendation', api.recommendation()],
      ['prediction', api.prediction()],
      ['green', api.greenSummary()],
      ['faults', api.myFaultReports()],
      ['waitlist', api.myWaitlist()]
    ];
    if (role === 'ADMIN') jobs.push(['admin', api.adminSummary()], ['adminFaults', api.adminFaultReports()]);
    const results = await Promise.allSettled(jobs.map(([, p]) => p));
    let anyUnreachable = false;
    results.forEach((result, i) => {
      const key = jobs[i][0];
      if (result.status === 'rejected') {
        if (result.reason instanceof ApiError && result.reason.unreachable) anyUnreachable = true;
        return;
      }
      const value = result.value;
      if (key === 'zones' && Array.isArray(value) && value.length) {
        const mapped = value.map(mapZone);
        setZones(mapped);
        setZoneId((prev) => (mapped.some((z) => z.id === prev) ? prev : mapped[0].id));
        setZoneFilter((prev) => (prev === 'ALL' || mapped.some((z) => z.id === prev) ? prev : 'ALL'));
        // Real-time guard: if the slot being booked was just taken in
        // another window, close the sheet instead of failing at confirm.
        const picked = selectedSlotRef.current;
        if (picked) {
          const fresh = mapped.flatMap((z) => z.slots).find((slot) => slot.code === picked.code);
          if (fresh && fresh.status !== 'AVAILABLE') {
            setSelectedSlot(null);
            showToast(`Slot ${picked.code} was just taken — pick another free slot`);
          }
        }
      }
      if (key === 'chargers' && Array.isArray(value)) setChargers(value.map(mapCharger));
      if (key === 'bookings' && Array.isArray(value)) setBookings(value.map(mapBooking));
      if (key === 'charging' && Array.isArray(value)) setChargingSessions(value.map(mapChargingSession));
      if (key === 'payments' && Array.isArray(value)) setPayments(value.map(mapPayment));
      if (key === 'notifications' && Array.isArray(value)) setNotifications(value.map(mapNotification));
      if (key === 'me' && value) setUser((prev) => (prev ? { ...prev, ...mapUser(value) } : prev));
      if (key === 'admin' && value) setAdminSummary(value);
      if (key === 'recommendation' && value) setLiveRecommendation(value);
      if (key === 'prediction' && value) setLivePrediction(value);
      if (key === 'green' && value) setGreenSummary(value);
      if (key === 'faults' && Array.isArray(value)) setFaultReports(value);
      if (key === 'waitlist' && Array.isArray(value)) {
        // A waitlisted slot freeing up must be impossible to miss: toast it
        // the moment a refresh first sees the OFFERED state.
        value.forEach((entry) => {
          const before = waitlistRef.current.find((e) => e.id === entry.id);
          if (entry.status === 'OFFERED' && before?.status !== 'OFFERED') {
            showToast(`🎉 Slot ${entry.slotCode} is free now — you are first in the waitlist. Book it from Parking before someone else does!`, 'success', `offered-${entry.id}`);
          }
        });
        waitlistRef.current = value;
        setWaitlistEntries(value);
      }
      if (key === 'adminFaults' && Array.isArray(value)) setAdminFaultReports(value);
    });
    setConnected(!anyUnreachable);
    if (!anyUnreachable) setUpdatedAt(new Date());
    return !anyUnreachable;
  }, []);

  // Restore a live session if a JWT from an earlier login is still valid.
  useEffect(() => {
    if (!api.hasToken()) return;
    (async () => {
      try {
        const me = await api.me();
        setMode('live');
        setConnected(true);
        setUser(mapUser(me));
        setView(me.role === 'ADMIN' ? 'admin' : 'home');
        await refreshLive(me.role);
      } catch (error) {
        if (error instanceof ApiError && !error.unreachable) api.logout();
      }
    })();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Live mode, real-time first: the backend pushes an SSE event the moment
  // any booking / check-in / check-out / cancel changes availability, and
  // this window refreshes its grid immediately — no reload, no waiting.
  // Polling stays only as a safety net: every 10 seconds while the stream
  // is down, every 60 seconds while it is up.
  useEffect(() => {
    if (mode !== 'live' || !user) { setStreamLive(false); return undefined; }
    let debounce = null;
    const unsubscribe = api.subscribeAvailability(
      () => {
        clearTimeout(debounce);
        debounce = setTimeout(() => refreshLive(userRef.current?.role), 250);
      },
      (up) => setStreamLive(up)
    );
    return () => { clearTimeout(debounce); unsubscribe(); };
    // Re-subscribe only when the session itself changes, not on profile edits.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [mode, user?.campusId, refreshLive]);

  useEffect(() => {
    if (mode !== 'live' || !user) return undefined;
    const timer = setInterval(
      () => { refreshLive(userRef.current?.role); },
      streamLive ? 60000 : 10000
    );
    return () => clearInterval(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [mode, user?.campusId, streamLive, refreshLive]);

  // Demo mode only: simulate a vehicle arriving/leaving every ~25 seconds.
  useEffect(() => {
    if (!user || mode !== 'demo') return undefined;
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
  }, [user, mode]);

  async function handleLogin(campusId, password) {
    const id = campusId.trim().toUpperCase();
    const role = roleFromId(id);
    if (!role) {
      showToast('Use a valid campus ID: STU-…, STF-… or ADM-…');
      return;
    }
    setBusy(true);
    try {
      const result = await api.login(id, password);
      // Backend answered: this is a real login with real data.
      setMode('live');
      setConnected(true);
      setUser(mapUser(result.user));
      setBookings([]);
      setChargingSessions([]);
      setNotifications([]);
      setLiveRecommendation(null);
    setLivePrediction(null);
    setGreenSummary(null);
      setFaultReports([]);
      setAdminFaultReports([]);
      setZoneFilter('ALL');
      setSelectedSlot(null);
      setView(result.user.role === 'ADMIN' ? 'admin' : 'home');
      showToast(`Welcome back, ${result.user.fullName} — live backend connected`);
      await refreshLive(result.user.role);
    } catch (error) {
      if (error instanceof ApiError && error.unreachable) {
        // Backend is down: demo mode, clearly labelled as such.
        setMode('demo');
        setConnected(false);
        setZones(demoZones);
        setChargers(demoChargers);
        setBookings(initialBookings);
        setNotifications(initialNotifications);
        setAdminSummary(null);
        setUser(demoUsers[id] || {
          campusId: id, name: role === 'ADMIN' ? 'Campus Admin' : 'Campus User', role,
          department: role === 'STAFF' ? 'Faculty' : 'Student', vehicle: 'TN-38-EV-2026 · EV car',
          greenPoints: 120, wallet: 500
        });
        setView(role === 'ADMIN' ? 'admin' : 'home');
        showToast('Backend not reachable — demo mode. Start the backend on :8080 for live data.');
      } else {
        // Backend answered with an error (e.g. wrong password): show it,
        // never mask it by silently logging into demo data.
        showToast(error.message || 'Login failed');
      }
    } finally {
      setBusy(false);
    }
  }

  async function handleRegister(payload) {
    setBusy(true);
    try {
      const result = await api.register(payload);
      // Backend created the account and returned a JWT: go straight in, live.
      setMode('live');
      setConnected(true);
      setUser(mapUser(result.user));
      setBookings([]);
      setChargingSessions([]);
      setNotifications([]);
      setLiveRecommendation(null);
    setLivePrediction(null);
    setGreenSummary(null);
      setFaultReports([]);
      setAdminFaultReports([]);
      setZoneFilter('ALL');
      setSelectedSlot(null);
      setView('profile');
      showToast(`Account created — welcome, ${result.user.fullName}. This is your profile.`);
      await refreshLive(result.user.role);
    } catch (error) {
      // Registration never falls back to demo: a duplicate campus ID, a
      // validation error, or a down backend must be shown exactly as-is.
      if (error instanceof ApiError && error.unreachable) {
        showToast('Backend not reachable — account was NOT created. Start the backend on :8080, then register again.');
      } else {
        showToast(error.message || 'Registration failed');
      }
    } finally {
      setBusy(false);
    }
  }

  async function handleSaveProfile(payload) {
    if (mode !== 'live') {
      // Demo mode has no database: update the screen only and say so.
      setUser((prev) => ({
        ...prev,
        name: payload.fullName, email: payload.email, phone: payload.phone,
        department: payload.department, vehicleNumber: payload.vehicleNumber,
        vehicleModel: payload.vehicleModel, fuelType: payload.fuelType,
        vehicleCategory: payload.vehicleCategory,
        accessiblePermit: !!payload.accessiblePermit,
        vehicle: payload.vehicleNumber
          ? `${payload.vehicleNumber}${payload.vehicleModel ? ` · ${payload.vehicleModel}` : ''}`
          : '—'
      }));
      showToast('Demo mode — profile updated on screen only, not saved. Login with the backend running to save it.');
      return true;
    }
    setBusy(true);
    try {
      const updated = await api.updateProfile(payload);
      setUser((prev) => ({ ...prev, ...mapUser(updated) }));
      setConnected(true);
      showToast(`✅ Profile saved${payload.accessiblePermit ? ' — accessible bay ♿ is ON for your account' : ''}.`);
      // Vehicle may have changed: recompute the smart recommendation.
      refreshLive(updated.role);
      return true;
    } catch (error) {
      showToast(error.unreachable
        ? 'Backend unreachable — profile was NOT saved. Check the backend and retry.'
        : error.message);
      return false;
    } finally {
      setBusy(false);
    }
  }

  function handleLogout() {
    api.logout();
    setToasts([]); clearMapNotice(); setSelectedSlot(null); setSelectedCharger(null);
    setPayTarget(null); setFaultCharger(null);
    setUser(null);
    setMode(null);
    setConnected(false);
    setZones(demoZones);
    setChargers(demoChargers);
    setBookings(initialBookings);
    setChargingSessions([]);
    setNotifications(initialNotifications);
    setAdminSummary(null);
    setFaultReports([]);
    setAdminFaultReports([]);
    setLiveRecommendation(null);
    setLivePrediction(null);
    setGreenSummary(null);
    setZoneFilter('ALL');
    setSelectedSlot(null);
    setView('home');
    showToast('Logged out. See you soon!', 'info');
  }

  function notify(title, message, tone = 'green') {
    setNotifications((prev) => [{ id: Date.now(), title, message, time: 'Just now', read: false, tone }, ...prev]);
  }

  /** Show slot-tap feedback instantly: floating card + tapped-bay ring. */
  function showMapNotice(message, slot) {
    setMapNotice(message);
    setTappedSlotCode(slot?.code || '');
    setMapNoticeSeq((n) => n + 1);
  }

  function clearMapNotice() {
    setMapNotice('');
    setWaitlistCandidate(null);
    setTappedSlotCode('');
  }

  function selectSlot(slot, slotZone) {
    // Accessible bays are for permit holders (backend enforces this too):
    // explain on the map instead of failing at confirm time.
    if (slot.type === 'ACCESSIBLE' && !user?.accessiblePermit) {
      setSelectedSlot(null);
      setWaitlistCandidate(null);
      showMapNotice(`Slot ${slot.code} in ${slotZone.name} is an accessible bay ♿, reserved for users who need it. If you need an accessible bay, switch on "I need an accessible bay" in your Profile first; otherwise please pick a standard green slot.`, slot);
      return;
    }
    // A car cannot take a two-wheeler bay (backend enforces this too):
    // explain on the map instead of failing at confirm time.
    if (user?.vehicleNumber && slot.vehicleCategory && slot.vehicleCategory !== user.vehicleCategory) {
      setSelectedSlot(null);
      setWaitlistCandidate(null);
      showMapNotice(`Slot ${slot.code} in ${slotZone.name} is a ${slot.vehicleCategory === 'TWO_WHEELER' ? 'two-wheeler 🛵' : 'four-wheeler 🚗'} bay and does not fit your saved vehicle (${user.vehicleNumber}). Pick a green ${user.vehicleCategory === 'TWO_WHEELER' ? 'two-wheeler' : 'four-wheeler'} slot.`, slot);
      return;
    }
    setZoneId(slotZone.id);
    clearMapNotice();
    setSelectedSlot({ ...slot, zoneId: slotZone.id });
  }

  /** Tapping a non-green slot on the map explains exactly why it is blocked. */
  function tapUnavailableSlot(slot, slotZone) {
    setSelectedSlot(null);
    showMapNotice(slotUnavailableReason(slot, slotZone), slot);
    // Booked/occupied slots can be waitlisted; maintenance slots cannot.
    setWaitlistCandidate(
      slot.status === 'BOOKED' || slot.status === 'OCCUPIED'
        ? { slot, zone: slotZone } : null);
  }

  /** Join the tapped slot's waitlist queue (live backend or demo-local).
   *  Wilson 31 Dec: the floating card must disappear the moment Join is
   *  tapped and the result must be clearly visible — so the card closes
   *  first, a "Joining…" toast shows at the top, and that same toast is
   *  replaced by the position result (or the error). Nothing overlaps. */
  async function joinWaitlist() {
    if (!waitlistCandidate || busy) return;
    const { slot, zone: slotZone } = waitlistCandidate;
    clearMapNotice();
    if (mode !== 'live') {
      if (waitlistEntries.some((e) => e.slotCode === slot.code)) {
        showToast(`You are already on the waitlist for ${slot.code} — see My waitlist on the Parking page (demo)`, 'warn', 'waitlist-join');
        return;
      }
      const entry = {
        id: `demo-${Date.now()}`, slotCode: slot.code, zoneName: slotZone.name,
        slotStatus: slot.status, status: 'WAITING', position: 1
      };
      setWaitlistEntries((prev) => [entry, ...prev]);
      waitlistRef.current = [entry, ...waitlistRef.current];
      showToast(`✅ You're #1 in the waitlist for ${slot.code} — we'll notify you first when it frees (demo)`, 'success', 'waitlist-join');
      return;
    }
    setBusy(true); setBusyAction('waitlist-join');
    showToast(`Joining the waitlist for ${slot.code}…`, 'info', 'waitlist-join');
    try {
      const entry = await api.joinWaitlist(slot.code);
      showToast(`✅ You're #${entry.position} in the waitlist for ${entry.slotCode} — we'll notify you first when it frees. See My waitlist below.`, 'success', 'waitlist-join');
      await refreshLive(user.role);
    } catch (error) {
      showToast(error.unreachable
        ? 'Backend unreachable — you were NOT added to the waitlist. Tap the slot and try again.'
        : `${error.message || 'Could not join the waitlist'} — tap the slot to try again.`, 'error', 'waitlist-join');
    } finally {
      setBusy(false); setBusyAction('');
    }
  }

  async function leaveWaitlist(entry) {
    if (busy) return;
    if (mode !== 'live') {
      setWaitlistEntries((prev) => prev.filter((e) => e.id !== entry.id));
      waitlistRef.current = waitlistRef.current.filter((e) => e.id !== entry.id);
      showToast(`Left the waitlist for ${entry.slotCode} (demo)`);
      return;
    }
    setBusy(true); setBusyAction(`leave-${entry.id}`);
    try {
      await api.leaveWaitlist(entry.id);
      setWaitlistEntries((prev) => prev.filter((e) => e.id !== entry.id));
      waitlistRef.current = waitlistRef.current.filter((e) => e.id !== entry.id);
      showToast(`Left the waitlist for ${entry.slotCode}`);
      await refreshLive(user.role);
    } catch (error) {
      showToast(error.unreachable ? 'Backend unreachable — still on the waitlist. Try again.' : (error.message || 'Could not leave the waitlist'), 'error');
    } finally {
      setBusy(false); setBusyAction('');
    }
  }

  /** Jump from the smart recommendation straight into its booking sheet. */
  function bookRecommended(rec) {
    if (!rec?.available) return;
    const recZone = zones.find((z) => z.id === rec.zoneId);
    const recSlot = recZone?.slots.find((s) => s.code === rec.slotCode);
    if (!recZone || !recSlot || recSlot.status !== 'AVAILABLE') {
      showToast('That recommended slot was just taken. Refreshing availability…');
      if (mode === 'live') refreshLive(user.role);
      return;
    }
    setZoneFilter(recZone.id);
    selectSlot(recSlot, recZone);
    setView('parking');
  }

  async function confirmParking() {
    if (!selectedSlot || busy) return;
    const rate = isPeak ? bookingZone.peakRate : bookingZone.hourlyRate;
    const bundleCharger = bundle ? chargers.find((c) => c.zone === bookingZone.name && c.status === 'AVAILABLE') : null;
    // Same estimate formula as the backend: power x hours x 0.8, capped at 40 kWh.
    const chargeKwh = bundleCharger ? Math.min(40, bundleCharger.powerKw * duration * 0.8) : 0;
    const amount = Math.round(rate * duration + (bundleCharger ? chargeKwh * bundleCharger.pricePerKwh : 0));

    if (mode === 'live') {
      setBusy(true); setBusyAction('book-parking');
      try {
        const created = await api.createBooking({
          type: bundleCharger ? 'BUNDLE' : 'PARKING',
          slotCode: selectedSlot.code,
          chargerCode: bundleCharger?.code || null,
          startTime: `${date}T${startTime}:00`,
          durationHours: duration
        });
        setSelectedSlot(null);
        setView('bookings');
        showToast(`✅ Booked ${selectedSlot.code} · ${money(created.amount)} · ${created.bookingCode} — your QR pass is below. Pay or check in from here.`);
        await refreshLive(user.role);
      } catch (error) {
        showToast(error.unreachable ? 'Backend unreachable — booking not saved. Check the backend and retry.' : error.message);
        await refreshLive(user.role);
      } finally {
        setBusy(false); setBusyAction('');
      }
      return;
    }

    const id = `BKG-${1043 + bookings.length}`;
    const booking = {
      id, type: bundleCharger ? 'BUNDLE' : 'PARKING',
      title: `${bookingZone.name} · Slot ${selectedSlot.code}${bundleCharger ? ` + ${bundleCharger.code}` : ''}`,
      date: date === today() ? 'Today' : date, time: `${startTime} · ${duration} hr`,
      status: 'CONFIRMED', amount, qr: `CP-${id}-${selectedSlot.code}`,
      detail: bundleCharger
        ? `Park + Charge bundle · est. ${chargeKwh.toFixed(1)} kWh by departure${isSolar ? ' · solar hours, +60 Green Points' : ''}`
        : `${money(rate)}/hr${isPeak ? ' peak rate' : ''} · free cancellation up to 30 min before`
    };
    setZones((prev) => prev.map((z) => z.id !== bookingZone.id ? z : {
      ...z, slots: z.slots.map((s) => s.code === selectedSlot.code ? { ...s, status: 'BOOKED' } : s)
    }));
    if (bundleCharger) {
      setChargers((prev) => prev.map((c) => c.id === bundleCharger.id ? { ...c, status: 'BOOKED' } : c));
      setChargingSessions((prev) => [{
        id: `demo-${id}`, bookingId: null, bookingCode: id, chargerCode: bundleCharger.code,
        zoneName: bookingZone.name, status: 'SCHEDULED', startedAt: null, endedAt: null,
        elapsedMinutes: 0, energyKwh: chargeKwh, cost: Math.round(chargeKwh * bundleCharger.pricePerKwh),
        greenPointsEarned: isSolar ? 60 : 25, powerKw: bundleCharger.powerKw,
        pricePerKwh: bundleCharger.pricePerKwh
      }, ...prev]);
    }
    setBookings((prev) => [booking, ...prev]);
    notify('Booking confirmed', `${booking.title} is reserved for ${booking.time}. Show the QR pass at the gate.`);
    setSelectedSlot(null);
    setView('bookings');
    showToast(`Booked ${selectedSlot.code} · ${money(amount)} (demo)`);
  }

  async function confirmCharging() {
    if (!selectedCharger || busy) return;
    const kwh = Math.min(40, selectedCharger.powerKw * duration * 0.8);
    const amount = Math.round(kwh * selectedCharger.pricePerKwh);
    const points = isSolar ? 60 : 25;

    if (mode === 'live') {
      setBusy(true); setBusyAction('book-ev');
      try {
        const created = await api.createBooking({
          type: 'EV', chargerCode: selectedCharger.code,
          startTime: `${date}T${startTime}:00`, durationHours: duration
        });
        setSelectedCharger(null);
        setView('bookings');
        showToast(`✅ Charger ${selectedCharger.code} booked · ${money(created.amount)} · ${created.bookingCode} — start charging from EV Charge when you plug in.`);
        await refreshLive(user.role);
      } catch (error) {
        showToast(error.unreachable ? 'Backend unreachable — booking not saved. Check the backend and retry.' : error.message);
        await refreshLive(user.role);
      } finally {
        setBusy(false); setBusyAction('');
      }
      return;
    }

    const id = `BKG-${1043 + bookings.length}`;
    const booking = {
      id, type: 'EV', title: `${selectedCharger.code} · ${selectedCharger.connector} charger`,
      date: date === today() ? 'Today' : date, time: `${startTime} · ${duration} hr`,
      status: 'CONFIRMED', amount, qr: `CP-${id}-${selectedCharger.code}`,
      detail: `Est. ${kwh.toFixed(1)} kWh · +${points} Green Points${isSolar ? ' (solar hours)' : ''}`
    };
    setChargers((prev) => prev.map((c) => c.id === selectedCharger.id ? { ...c, status: 'BOOKED' } : c));
    setChargingSessions((prev) => [{
      id: `demo-${id}`, bookingId: null, bookingCode: id, chargerCode: selectedCharger.code,
      zoneName: selectedCharger.zone, status: 'SCHEDULED', startedAt: null, endedAt: null,
      elapsedMinutes: 0, energyKwh: kwh, cost: amount, greenPointsEarned: points,
      powerKw: selectedCharger.powerKw, pricePerKwh: selectedCharger.pricePerKwh
    }, ...prev]);
    setBookings((prev) => [booking, ...prev]);
    setUser((prev) => ({ ...prev, greenPoints: prev.greenPoints + points }));
    notify('Charger booked', `${selectedCharger.code} at ${selectedCharger.zone} is reserved. You will earn ${points} Green Points.`);
    setSelectedCharger(null);
    setView('bookings');
    showToast(`Charger ${selectedCharger.code} booked · ${money(amount)} (demo)`);
  }

  /**
   * Start/stop an EV charging session. LIVE: the backend bills the energy
   * actually delivered and frees the charger. DEMO: same maths on screen
   * only (power x minutes x 0.8, capped at 40 kWh), clearly a demo.
   */
  async function chargingAction(session, action) {
    if (busy) return;
    if (mode === 'live' && session.bookingId) {
      setBusy(true); setBusyAction(`charge-${session.id}-${action}`);
      try {
        const updated = await api.chargingAction(session.bookingId, action);
        showToast(action === 'start'
          ? `Charging started on ${updated.chargerCode} · est. ${Number(updated.energyKwh).toFixed(1)} kWh`
          : `✅ Charging complete · ${Number(updated.energyKwh).toFixed(2)} kWh delivered · bill ${money(updated.cost)} — pay it from My Bookings.`);
        await refreshLive(user.role);
      } catch (error) {
        showToast(error.unreachable ? 'Backend unreachable — session not changed.' : error.message);
      } finally {
        setBusy(false); setBusyAction('');
      }
      return;
    }
    const now = new Date();
    setChargingSessions((prev) => prev.map((s) => {
      if (s.id !== session.id) return s;
      if (action === 'start') return { ...s, status: 'CHARGING', startedAt: now.toISOString() };
      const minutes = Math.max(1, Math.round((now - new Date(s.startedAt)) / 60000));
      const kwh = Math.min(40, (s.powerKw || 22) * (minutes / 60) * 0.8);
      return {
        ...s, status: 'COMPLETED', endedAt: now.toISOString(), elapsedMinutes: minutes,
        energyKwh: kwh, cost: Math.round(kwh * (s.pricePerKwh || 15))
      };
    }));
    setChargers((prev) => prev.map((c) => c.code === session.chargerCode
      ? { ...c, status: action === 'start' ? 'CHARGING' : 'AVAILABLE' } : c));
    showToast(action === 'start'
      ? `Charging started on ${session.chargerCode} (demo)`
      : `Charging stopped on ${session.chargerCode} (demo)`);
  }

  /**
   * Report a charger fault. LIVE: backend marks an idle charger
   * MAINTENANCE and notifies admin. DEMO: same change on screen only.
   */
  async function submitFaultReport() {
    if (!faultCharger || busy) return;
    if (!faultDescription.trim()) { showToast('Describe the fault in one line first', 'warn'); document.getElementById('fault-description')?.focus(); return; }
    if (mode === 'live') {
      setBusy(true); setBusyAction('fault-submit');
      try {
        const created = await api.reportChargerFault(faultCharger.code,
          { faultType, description: faultDescription.trim() });
        showToast(`Fault reported for ${created.chargerCode} · charger is now ${created.chargerStatus}`);
        setFaultCharger(null); setFaultDescription('');
        await refreshLive(user.role);
      } catch (error) {
        showToast(error.unreachable ? 'Backend unreachable — fault NOT reported.' : error.message);
      } finally { setBusy(false); setBusyAction(''); }
      return;
    }
    const report = {
      id: `demo-${Date.now()}`, chargerCode: faultCharger.code, zoneName: faultCharger.zone,
      chargerStatus: 'MAINTENANCE', reportedByCampusId: user.campusId,
      faultType, description: faultDescription.trim(), status: 'OPEN',
      createdAt: new Date().toISOString()
    };
    setFaultReports((prev) => [report, ...prev]);
    setAdminFaultReports((prev) => [report, ...prev]);
    setChargers((prev) => prev.map((c) => c.code === faultCharger.code && c.status === 'AVAILABLE'
      ? { ...c, status: 'MAINTENANCE' } : c));
    notify('Fault report received', `${faultCharger.code} fault reported (demo). Admin will check it.`, 'amber');
    showToast(`Fault reported for ${faultCharger.code} (demo)`);
    setFaultCharger(null); setFaultDescription('');
  }

  /** Admin resolves a fault; last open report frees the charger. */
  async function resolveFault(report) {
    if (busy) return;
    if (mode === 'live') {
      setBusy(true); setBusyAction(`fault-${report.id}`);
      try {
        const resolved = await api.resolveFaultReport(report.id, 'Maintenance completed');
        showToast(`${resolved.chargerCode} fault resolved · charger is now ${resolved.chargerStatus}`);
        await refreshLive(user.role);
      } catch (error) {
        showToast(error.unreachable ? 'Backend unreachable — not resolved.' : error.message);
      } finally { setBusy(false); setBusyAction(''); }
      return;
    }
    const stillOpen = adminFaultReports.some((r) => r.id !== report.id
      && r.chargerCode === report.chargerCode && r.status === 'OPEN');
    const done = (r) => r.id === report.id
      ? { ...r, status: 'RESOLVED', resolutionNote: 'Maintenance completed (demo)' } : r;
    setAdminFaultReports((prev) => prev.map(done));
    setFaultReports((prev) => prev.map(done));
    if (!stillOpen) {
      setChargers((prev) => prev.map((c) => c.code === report.chargerCode && c.status === 'MAINTENANCE'
        ? { ...c, status: 'AVAILABLE' } : c));
    }
    showToast(`${report.chargerCode} fault resolved (demo)`);
  }

  /**
   * Pay for a booking (simulated wallet/UPI/card — no real money moves).
   * LIVE: the backend charges amount + overstay fine, rejects a second
   * payment for the same booking with 409, and saves the receipt.
   * DEMO: same flow on screen only; wallet payments check the balance.
   */
  async function payBooking() {
    if (!payTarget || busy) return;
    const booking = payTarget;
    const due = booking.totalDue ?? booking.amount;
    if (mode === 'live' && booking.serverId) {
      setBusy(true); setBusyAction('pay');
      try {
        const paid = await api.payBooking(booking.serverId, payMethod);
        setPayTarget(null);
        showToast(`✅ Paid ${money(paid.amount)} for ${paid.bookingCode} · ${paid.transactionId} — receipt is in Payment history below.`);
        await refreshLive(user.role);
      } catch (error) {
        if (error.status === 409) {
          // Already paid (double tap / second window): close the sheet,
          // refresh so the PAID pill shows, and say so clearly.
          setPayTarget(null);
          showToast('Already paid for this booking — you were not charged again. See the PAID receipt below.', 'warn');
          await refreshLive(user.role);
        } else {
          // Keep the sheet open so the user can retry / change method.
          showToast(error.unreachable ? 'Backend unreachable — payment NOT saved. Check the backend and tap Pay again.' : `${error.message} — payment not saved, try again.`, 'error');
        }
      } finally { setBusy(false); setBusyAction(''); }
      return;
    }
    if (payMethod === 'WALLET' && user.wallet < due) {
      showToast(`Wallet balance ${money(user.wallet)} is less than ${money(due)} — pick UPI or card (demo)`);
      return;
    }
    const payment = {
      id: `demo-pay-${Date.now()}`, bookingId: null, bookingCode: booking.id,
      amount: due, fineAmount: booking.fineAmount || 0, method: payMethod,
      status: 'SUCCESS', transactionId: `TXN-DEMO${Math.floor(1000 + Math.random() * 9000)}`,
      paidAt: 'Just now'
    };
    setPayments((prev) => [payment, ...prev]);
    if (payMethod === 'WALLET') setUser((prev) => ({ ...prev, wallet: prev.wallet - due }));
    notify('Payment successful', `${money(due)} paid for ${booking.id} via ${paymentMethodLabel(payMethod)} (demo).`, 'amber');
    setPayTarget(null);
    showToast(`Paid ${money(due)} for ${booking.id} (demo) · ${payment.transactionId}`);
  }

  async function updateBooking(booking, action, status, message) {
    if (busy) return;
    setBusy(true); setBusyAction(`booking-${booking.id}-${action}`);
    try {
      if (mode === 'live' && booking.serverId) {
        const updated = await api.bookingAction(booking.serverId, action);
        setBookings((prev) => prev.map((b) => (b.serverId === booking.serverId ? mapBooking(updated) : b)));
        showToast(`✅ ${message}`);
        await refreshLive(user.role);
        return;
      }
      setBookings((prev) => prev.map((b) => b.id === booking.id ? { ...b, status } : b));
      if (message) notify('Booking update', message, 'blue');
      showToast(`✅ ${message || `Booking ${status.toLowerCase()}`} (demo)`);
    } catch (error) {
      showToast(error.unreachable ? 'Backend unreachable — change not saved. Try again.' : error.message, 'error');
    } finally {
      setBusy(false); setBusyAction('');
    }
  }

  async function markAllRead() {
    if (busy) return;
    if (unread === 0) { showToast('All notifications are already read', 'info'); return; }
    setNotifications((prev) => prev.map((n) => ({ ...n, read: true })));
    if (mode !== 'live') { showToast('✅ All notifications marked read (demo)'); return; }
    setBusy(true); setBusyAction('mark-read');
    try {
      await api.markAllNotificationsRead();
      showToast('✅ All notifications marked read');
    } catch {
      showToast('Could not save read status on the backend — it may reappear on refresh.', 'warn');
    } finally {
      setBusy(false); setBusyAction('');
    }
  }

  if (!user) return <Login onLogin={handleLogin} onRegister={handleRegister} toasts={toasts} onDismissToast={dismissToast} busy={busy} />;

  const tabs = [
    ['home', 'Home'], ['parking', 'Parking'], ['ev', 'EV Charge'],
    ['bookings', 'My Bookings'], ['alerts', `Alerts${unread ? ` (${unread})` : ''}`],
    ['profile', 'Profile'],
    ...(user.role === 'ADMIN' ? [['admin', 'Admin']] : [])
  ];

  return (
    <div className="shell">
      <header className="topbar">
        <div className="brand"><span className="brand-mark">P</span><div><strong>CampusPark EV</strong><small>Smart parking · EV charging</small></div></div>
        <div className="user-chip">
          <div><strong>{user.name}</strong><small>{user.campusId} · {user.role}</small></div>
          <button className="ghost" onClick={handleLogout}>Logout</button>
        </div>
      </header>

      <div className={`mode-banner ${backendLive ? 'live' : mode === 'live' ? 'offline' : 'demo'}`} role="status">
        {backendLive && <>🟢 <strong>LIVE mode</strong> — real data from the Spring Boot backend · {streamLive ? 'real-time stream connected' : 'refreshing every 10 seconds'} · updated {updatedAt.toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit', second: '2-digit' })}</>}
        {mode === 'live' && !connected && <>🔴 <strong>Backend connection lost</strong> — showing the last live data. Check the backend on :8080; the app reconnects automatically.</>}
        {mode === 'demo' && <>🟡 <strong>DEMO mode</strong> — backend not connected, showing sample data. Start the backend on :8080 and login again for live data.</>}
      </div>

      <nav className="tabs" aria-label="Main">
        {tabs.map(([key, label]) => (
          <button key={key} className={view === key ? 'active' : ''} onClick={() => setView(key)}>{label}</button>
        ))}
      </nav>

      <main>
        {view === 'home' && (
          <Home user={user} zones={zones} chargers={chargers} totals={totals} mode={mode}
            recommendation={recommendation} onBookRecommended={bookRecommended}
            prediction={prediction} predictionSource={predictionSource} green={green}
            go={(v, zid) => { if (zid) { setZoneId(zid); setZoneFilter(zid); } setView(v); }} />
        )}

        {view === 'parking' && (
          <section>
            <div className="section-head">
              <div><h1>Live parking availability</h1><p><span className="live-dot" /> {backendLive ? (streamLive ? 'Real-time from backend — bookings in other windows appear here instantly' : 'Live from backend') : mode === 'demo' ? 'Demo data' : 'Last live data'} · updated {updatedAt.toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit', second: '2-digit' })} · {totals.available} of {totals.total} slots free</p></div>
              <label className="toggle"><input type="checkbox" checked={onlyAvailable} onChange={(e) => setOnlyAvailable(e.target.checked)} /> Available only</label>
            </div>

            <RecommendationCard recommendation={recommendation} mode={mode} backendLive={backendLive} busy={busy}
              onBook={bookRecommended} />

            <div className="view-toggle" role="tablist" aria-label="Parking view">
              <button role="tab" aria-selected={parkingView === 'list'}
                className={parkingView === 'list' ? 'active' : ''}
                onClick={() => { setParkingView('list'); clearMapNotice(); }}>☰ Slot list</button>
              <button role="tab" aria-selected={parkingView === 'map'}
                className={parkingView === 'map' ? 'active' : ''}
                onClick={() => { setParkingView('map'); clearMapNotice(); }}>🗺️ Campus map</button>
            </div>

            {parkingView === 'map' && (
              <>
                <CampusMap zones={zones} prediction={prediction} selectedSlot={selectedSlot} tappedSlotCode={tappedSlotCode}
                  recommendedSlotCode={recommendation?.available ? recommendation.slotCode : null}
                  onSelect={selectSlot} onUnavailable={tapUnavailableSlot} />
                <PredictionCard prediction={prediction} sourceLabel={predictionSource} />
              </>
            )}

            {parkingView === 'list' && (<>
            <div className="zone-tabs" role="tablist" aria-label="Filter by zone">
              <button role="tab" aria-selected={zoneFilter === 'ALL'}
                className={zoneFilter === 'ALL' ? 'active' : ''}
                onClick={() => { setZoneFilter('ALL'); setSelectedSlot(null); clearMapNotice(); }}>
                <strong>All zones</strong>
                <small>{totals.available}/{totals.total} free</small>
              </button>
              {zones.map((z) => {
                const stats = zoneStats(z);
                return (
                  <button key={z.id} role="tab" aria-selected={zoneFilter === z.id}
                    className={zoneFilter === z.id ? 'active' : ''}
                    onClick={() => { setZoneFilter(z.id); setZoneId(z.id); setSelectedSlot(null); clearMapNotice(); }}>
                    <strong>{z.name}</strong>
                    <small>{stats.available}/{stats.total} free · {stats.occupancy}% full</small>
                  </button>
                );
              })}
            </div>

            {visibleZones.map((visibleZone) => (
              <ZoneSection key={visibleZone.id} zone={visibleZone} onlyAvailable={onlyAvailable}
                selectedSlot={selectedSlot} tappedSlotCode={tappedSlotCode} recommendedSlotCode={recommendation?.available ? recommendation.slotCode : null}
                onSelect={(slot) => selectSlot(slot, visibleZone)}
                onUnavailable={(slot) => tapUnavailableSlot(slot, visibleZone)} />
            ))}
            </>)}

            {selectedSlot && (
              <BookingSheet title={`Book slot ${selectedSlot.code} · ${bookingZone.name}`}
                date={date} setDate={setDate} startTime={startTime} setStartTime={setStartTime}
                duration={duration} setDuration={setDuration} isPeak={isPeak} isSolar={isSolar} busy={busy}
                extra={(
                  <label className="bundle">
                    <input type="checkbox" checked={bundle} onChange={(e) => setBundle(e.target.checked)} />
                    <span><strong>Park + Charge bundle</strong><small>Add the free {bookingZone.name} EV charger and charge while you park. We suggest finishing by departure time{isSolar ? ' — solar hours, best Green Points' : ''}.</small></span>
                  </label>
                )}
                price={Math.round((isPeak ? bookingZone.peakRate : bookingZone.hourlyRate) * duration)}
                priceNote={bundle ? '+ charging by kWh used' : undefined}
                onConfirm={confirmParking} onClose={() => setSelectedSlot(null)} />
            )}

            {waitlistEntries.length > 0 && (
              <div className="card">
                <h2>My waitlist</h2>
                {waitlistEntries.map((entry) => (
                  <div key={entry.id} className="actions">
                    <span>
                      <strong>{entry.slotCode}</strong> · {entry.zoneName} —{' '}
                      {entry.status === 'OFFERED'
                        ? '🎉 slot is FREE now — tap a green slot above to book it before someone else does!'
                        : `position ${entry.position} in the queue`}
                    </span>
                    <button className="ghost" disabled={busy} onClick={() => leaveWaitlist(entry)}>{busyAction === `leave-${entry.id}` ? 'Leaving…' : 'Leave'}</button>
                  </div>
                ))}
                <p className="muted">When a waitlisted slot frees up (cancel, check-out or no-show release), the first person in the queue is notified first.</p>
              </div>
            )}
            {mapNotice && (
              <div key={mapNoticeSeq} className="map-notice-float" role="status" aria-live="polite">
                <p>{mapNotice}</p>
                <div className="map-notice-actions">
                  {waitlistCandidate && (
                    <button className="primary" disabled={busy} onClick={joinWaitlist}>
                      {busyAction === 'waitlist-join' ? 'Joining…' : `Join waitlist for ${waitlistCandidate.slot.code}`}
                    </button>
                  )}
                  <button className="ghost" disabled={busy} onClick={clearMapNotice}>Close</button>
                </div>
              </div>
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
                  {charger.status === 'CHARGING' && (charger.battery != null ? (
                    <><div className="progress"><span style={{ width: `${charger.battery}%` }} /></div>
                    <small>{charger.battery}% charged · about {charger.minutesLeft} min left</small></>
                  ) : <small>Charging in progress</small>)}
                  {charger.status === 'MAINTENANCE' && <small>Fault reported · technician assigned</small>}
                  <div className="actions">
                    <button className="primary" disabled={charger.status !== 'AVAILABLE'} onClick={() => setSelectedCharger(charger)}>
                      {charger.status === 'AVAILABLE' ? 'Book charger' : charger.status === 'MAINTENANCE' ? 'Under maintenance' : 'Charger busy'}
                    </button>
                    <button className="ghost" onClick={() => { setFaultCharger(charger); setFaultDescription(''); }}>
                      Report fault
                    </button>
                  </div>
                </article>
              ))}
            </div>
            {faultCharger && (
              <div className="card sheet" id="fault-sheet">
                <h2>Report fault · {faultCharger.code} · {faultCharger.zone}</h2>
                <p className="muted">An idle charger goes under maintenance immediately, so nobody books a broken charger. Admin is notified.</p>
                <div className="form-grid">
                  <label>Fault type
                    <select value={faultType} onChange={(e) => setFaultType(e.target.value)}>
                      {FAULT_TYPES.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
                    </select>
                  </label>
                  <label>What happened?
                    <input id="fault-description" value={faultDescription} maxLength={500}
                      onChange={(e) => setFaultDescription(e.target.value)}
                      placeholder="e.g. Plugged in, charging not starting" />
                  </label>
                </div>
                <div className="actions">
                  <button className="primary" disabled={busy} onClick={submitFaultReport}>{busyAction === 'fault-submit' ? 'Sending…' : 'Send fault report'}</button>
                  <button className="ghost" disabled={busy} onClick={() => setFaultCharger(null)}>Cancel</button>
                </div>
              </div>
            )}
            <div className="section-head"><div><h1>My fault reports</h1><p>{mode === 'live' ? 'Saved in the backend · admin resolves and you get a notification' : 'Demo reports on this screen only'}</p></div></div>
            {faultReports.length === 0 && (
              <div className="card"><p>No fault reports yet. If a charger is not working, tap Report fault on it above.</p></div>
            )}
            <div className="booking-list">
              {faultReports.map((report) => (
                <article className="card booking" key={report.id}>
                  <div className="booking-main">
                    <div className="charger-head"><strong>{report.chargerCode} · {report.zoneName}</strong><span className={`pill ${report.status.toLowerCase()}`}>{report.status}</span></div>
                    <p>{faultLabel(report.faultType)} · {report.description}</p>
                    <p className="muted">Reported {formatDateTime(report.createdAt)}{report.status === 'RESOLVED' ? ` · ${report.resolutionNote || 'Resolved'}` : ' · waiting for admin'}</p>
                  </div>
                </article>
              ))}
            </div>
            <div className="section-head"><div><h1>My charging sessions</h1><p>{mode === 'live' ? 'Start charging at the charger, stop when done — you pay only for the kWh delivered' : 'Demo sessions on this screen only'}</p></div></div>
            {chargingSessions.length === 0 && (
              <div className="card"><p>No charging sessions yet. Book a charger above, or a Park + Charge bundle from Parking, and it will appear here.</p></div>
            )}
            <div className="booking-list">
              {chargingSessions.map((session) => (
                <article className="card booking" key={session.id}>
                  <div className="booking-main">
                    <div className="charger-head"><strong>{session.chargerCode} · {session.zoneName}</strong><span className={`pill ${session.status.toLowerCase()}`}>{session.status}</span></div>
                    <p>{session.bookingCode} · {session.status === 'COMPLETED' ? 'Delivered' : 'Estimated'} {session.energyKwh.toFixed(2)} kWh · {money(session.cost)} · +{session.greenPointsEarned} Green Points</p>
                    {session.status === 'CHARGING' && <p className="muted">Charging for {session.elapsedMinutes} min · stop any time, billing is by kWh actually delivered</p>}
                    {session.status === 'SCHEDULED' && <p className="muted">Booked — tap Start charging when you plug in</p>}
                    <div className="actions">
                      {session.status === 'SCHEDULED' && <button className="primary small" disabled={busy} onClick={() => chargingAction(session, 'start')}>{busyAction === `charge-${session.id}-start` ? 'Starting…' : 'Start charging'}</button>}
                      {session.status === 'CHARGING' && <button className="primary small" disabled={busy} onClick={() => chargingAction(session, 'stop')}>{busyAction === `charge-${session.id}-stop` ? 'Stopping…' : 'Stop charging'}</button>}
                    </div>
                  </div>
                </article>
              ))}
            </div>
            {selectedCharger && (
              <BookingSheet title={`Book ${selectedCharger.code} · ${selectedCharger.zone}`}
                date={date} setDate={setDate} startTime={startTime} setStartTime={setStartTime}
                duration={duration} setDuration={setDuration} isPeak={isPeak} isSolar={isSolar} busy={busy}
                extra={<p className="hint">Estimated charge: <strong>{Math.min(40, selectedCharger.powerKw * duration * 0.8).toFixed(1)} kWh</strong> at {money(selectedCharger.pricePerKwh)}/kWh · +{isSolar ? 60 : 25} Green Points</p>}
                price={Math.round(Math.min(40, selectedCharger.powerKw * duration * 0.8) * selectedCharger.pricePerKwh)}
                onConfirm={confirmCharging} onClose={() => setSelectedCharger(null)} />
            )}
          </section>
        )}

        {view === 'bookings' && (
          <section>
            <div className="section-head"><div><h1>My bookings</h1><p>{mode === 'live' ? 'Saved in the backend database · show the QR pass at the gate' : `Wallet balance ${money(user.wallet)} · show the QR pass at the gate`}</p></div></div>
            {bookings.length === 0 && <div className="card"><p>No bookings yet. Book a parking slot or an EV charger to see it here.</p></div>}
            {payTarget && (
              <div className="card sheet" id="pay-sheet">
                <h2>Pay for {payTarget.id}</h2>
                <p className="muted">{payTarget.title} · booking {money(payTarget.amount)}
                  {(payTarget.fineAmount || 0) > 0 ? ` + overstay fine ${money(payTarget.fineAmount)}` : ''}
                  {' '}= <strong>{money(payTarget.totalDue ?? payTarget.amount)}</strong>.
                  Simulated payment — no real money moves{mode === 'demo' && payMethod === 'WALLET' ? ` · wallet balance ${money(user.wallet)}` : ''}.</p>
                <div className="form-grid">
                  <label>Payment method
                    <select value={payMethod} onChange={(e) => setPayMethod(e.target.value)}>
                      {PAYMENT_METHODS.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
                    </select>
                  </label>
                </div>
                <div className="actions">
                  <button className="primary" disabled={busy} onClick={payBooking}>
                    {busy ? 'Paying…' : `Pay ${money(payTarget.totalDue ?? payTarget.amount)}`}
                  </button>
                  <button className="ghost" disabled={busy} onClick={() => setPayTarget(null)}>Cancel</button>
                </div>
              </div>
            )}
            <div className="booking-list">
              {bookings.map((booking) => {
                const receipt = payments.find((p) => p.status === 'SUCCESS'
                  && (booking.serverId ? p.bookingId === booking.serverId : p.bookingCode === booking.id));
                return (
                <article className="card booking" key={booking.id}>
                  <QrPass value={booking.qr} />
                  <div className="booking-main">
                    <div className="charger-head"><strong>{booking.title}</strong><span className={`pill ${booking.status.toLowerCase()}`}>{booking.status}</span></div>
                    <p>{booking.id} · {booking.date} · {booking.time} · {money(booking.amount)}</p>
                    {booking.detail && <p className="muted">{booking.detail}</p>}
                    <div className="actions">
                      {receipt
                        ? <span className="pill success">PAID · {receipt.transactionId}</span>
                        : ['CONFIRMED', 'ACTIVE', 'COMPLETED'].includes(booking.status)
                          && <button className="primary small" disabled={busy} onClick={() => { setPayTarget(booking); setPayMethod('WALLET'); }}>Pay {money(booking.totalDue ?? booking.amount)}</button>}
                      {booking.status === 'CONFIRMED' && <button className="primary small" disabled={busy} onClick={() => updateBooking(booking, 'check-in', 'ACTIVE', `Checked in for ${booking.title} — enjoy your parking!`)}>{busyAction === `booking-${booking.id}-check-in` ? 'Checking in…' : 'Check in'}</button>}
                      {booking.status === 'ACTIVE' && <button className="primary small" disabled={busy} onClick={() => updateBooking(booking, 'check-out', 'COMPLETED', `Checked out of ${booking.title} — slot released. Pay below if not paid yet.`)}>{busyAction === `booking-${booking.id}-check-out` ? 'Checking out…' : 'Check out'}</button>}
                      {['CONFIRMED', 'ACTIVE'].includes(booking.status) && <button className="ghost small" disabled={busy} onClick={() => updateBooking(booking, 'cancel', 'CANCELLED', `${booking.title} cancelled — slot released for the waitlist.`)}>{busyAction === `booking-${booking.id}-cancel` ? 'Cancelling…' : 'Cancel'}</button>}
                    </div>
                  </div>
                </article>
                );
              })}
            </div>
            <div className="section-head"><div><h1>Payment history</h1><p>{mode === 'live' ? 'Receipts saved in the backend database' : 'Demo receipts on this screen only'} · simulated payments, no real money</p></div></div>
            {payments.length === 0 && <div className="card"><p>No payments yet. Pay for a booking above and the receipt will appear here.</p></div>}
            <div className="booking-list">
              {payments.map((payment) => (
                <article className="card booking" key={payment.id}>
                  <div className="booking-main">
                    <div className="charger-head"><strong>{money(payment.amount)} · {payment.bookingCode}</strong><span className={`pill ${payment.status.toLowerCase()}`}>{payment.status}</span></div>
                    <p>{paymentMethodLabel(payment.method)} · {payment.transactionId} · {payment.paidAt}
                      {payment.fineAmount > 0 ? ` · includes ${money(payment.fineAmount)} overstay fine` : ''}</p>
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
              <button className="ghost" disabled={busy} onClick={markAllRead}>{busyAction === 'mark-read' ? 'Marking…' : 'Mark all read'}</button>
            </div>
            {notifications.length === 0 && <div className="card"><p>No notifications yet.</p></div>}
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

        {view === 'profile' && (
          <Profile user={user} mode={mode} busy={busy} onSave={handleSaveProfile} />
        )}

        {view === 'admin' && user.role === 'ADMIN' && (
          <Admin zones={zones} chargers={chargers} totals={totals} summary={mode === 'live' ? adminSummary : null} faultReports={adminFaultReports} busy={busy} busyAction={busyAction} onResolveFault={resolveFault} />
        )}
      </main>

      <footer>CampusPark EV · Final year project · {backendLive ? '🟢 LIVE — connected to Spring Boot backend' : mode === 'live' ? '🔴 Backend connection lost' : '🟡 DEMO mode — start the backend on :8080 for live data'}</footer>
      <ToastStack toasts={toasts} onDismiss={dismissToast} />
    </div>
  );
}

/** Top-of-screen result toasts: stacked, colour-coded, closable. They can
 *  never hide behind the bottom floating slot card. */
function ToastStack({ toasts, onDismiss }) {
  if (!toasts.length) return null;
  return (
    <div className="toast-stack" aria-live="polite">
      {toasts.map((t) => (
        <div key={t.id} className={`toast ${t.tone}`} role="status">
          <span>{t.message}</span>
          <button type="button" aria-label="Dismiss message" onClick={() => onDismiss(t.id)}>✕</button>
        </div>
      ))}
    </div>
  );
}

function Login({ onLogin, onRegister, toasts, onDismissToast, busy }) {
  const [authView, setAuthView] = useState('login');
  const [campusId, setCampusId] = useState('STU-2026-001');
  const [password, setPassword] = useState('demo123');
  const [backendUp, setBackendUp] = useState(null);
  const role = roleFromId(campusId);

  useEffect(() => {
    let cancelled = false;
    const probe = async () => {
      const up = await api.health();
      if (!cancelled) setBackendUp(up);
    };
    probe();
    const timer = setInterval(probe, 5000);
    return () => { cancelled = true; clearInterval(timer); };
  }, []);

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
      <div className="card login-card">
        <div className="auth-toggle" role="tablist" aria-label="Login or register">
          <button type="button" role="tab" aria-selected={authView === 'login'}
            className={authView === 'login' ? 'active' : ''} onClick={() => setAuthView('login')}>Login</button>
          <button type="button" role="tab" aria-selected={authView === 'register'}
            className={authView === 'register' ? 'active' : ''} onClick={() => setAuthView('register')}>Register</button>
        </div>
        <p className={`mode-banner ${backendUp ? 'live' : backendUp === false ? 'demo' : ''}`} role="status">
          {backendUp === null && 'Checking backend…'}
          {backendUp === true && '🟢 Backend is LIVE — login and registration use real data'}
          {backendUp === false && '🟡 Backend offline — login uses demo data; registration needs the backend'}
        </p>
        {authView === 'login' ? (
          <form className="auth-form" onSubmit={(e) => { e.preventDefault(); onLogin(campusId, password); }}>
            <h2>Login with your campus ID</h2>
            <label>Campus ID
              <input value={campusId} onChange={(e) => setCampusId(e.target.value)} placeholder="STU-2026-001" autoComplete="username" />
            </label>
            {role && <p className="role-note">Detected role: <strong>{role}</strong></p>}
            <label>Password
              <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" />
            </label>
            <button className="primary big" type="submit" disabled={busy}>{busy ? 'Logging in…' : 'Login'}</button>
            <div className="demo-ids">
              <span>Demo accounts (password demo123):</span>
              {Object.keys(demoUsers).map((id) => (
                <button type="button" key={id} onClick={() => setCampusId(id)}>{id}</button>
              ))}
            </div>
            <p className="muted">New student or staff? <button type="button" className="link-button" onClick={() => setAuthView('register')}>Create your account</button></p>
          </form>
        ) : (
          <RegisterForm backendUp={backendUp} busy={busy} onRegister={onRegister}
            onBackToLogin={() => setAuthView('login')} />
        )}
      </div>
      <ToastStack toasts={toasts} onDismiss={onDismissToast} />
    </div>
  );
}

function RegisterForm({ backendUp, busy, onRegister, onBackToLogin }) {
  const [form, setForm] = useState({
    role: 'STUDENT', campusId: 'STU-2026-002', fullName: '', department: '',
    email: '', phone: '', vehicleNumber: '', vehicleModel: '',
    fuelType: 'EV', vehicleCategory: 'FOUR_WHEELER', password: '', confirmPassword: ''
  });
  const [formError, setFormError] = useState('');
  const set = (key) => (e) => setForm((prev) => ({ ...prev, [key]: e.target.value }));

  function changeRole(nextRole) {
    // Keep the campus ID prefix in step with the chosen role.
    setForm((prev) => {
      const prefix = nextRole === 'STAFF' ? 'STF-' : 'STU-';
      const suffix = prev.campusId.replace(/^(STU|STF|ADM)-/i, '');
      return { ...prev, role: nextRole, campusId: prefix + (suffix || '2026-002') };
    });
  }

  function submit(e) {
    e.preventDefault();
    const campusId = form.campusId.trim().toUpperCase();
    if (roleFromId(campusId) !== form.role) {
      setFormError(`Campus ID must start with ${form.role === 'STAFF' ? 'STF-' : 'STU-'} for a ${form.role.toLowerCase()} account.`);
      return;
    }
    if (form.password.length < 6) {
      setFormError('Password must be at least 6 characters.');
      return;
    }
    if (form.password !== form.confirmPassword) {
      setFormError('Passwords do not match. Type the same password twice.');
      return;
    }
    setFormError('');
    onRegister({
      campusId, fullName: form.fullName.trim(), role: form.role,
      email: form.email.trim() || null, phone: form.phone.trim() || null,
      department: form.department.trim() || null,
      vehicleNumber: form.vehicleNumber.trim().toUpperCase() || null,
      vehicleModel: form.vehicleModel.trim() || null,
      fuelType: form.fuelType, vehicleCategory: form.vehicleCategory,
      password: form.password
    });
  }

  return (
    <form className="auth-form" onSubmit={submit}>
      <h2>Create your account</h2>
      <p className="muted">For a new student or staff member. Your campus ID is your login ID — it must be unique.</p>
      {backendUp === false && (
        <p className="hint amber">Backend is offline, so registration cannot save yet. Start the backend on :8080 first — the form will not create a fake demo account.</p>
      )}
      <div className="form-grid">
        <label>I am a
          <select value={form.role} onChange={(e) => changeRole(e.target.value)}>
            <option value="STUDENT">Student</option>
            <option value="STAFF">Staff</option>
          </select>
        </label>
        <label>Campus ID
          <input value={form.campusId} onChange={set('campusId')} placeholder="STU-2026-002" autoComplete="username" required />
        </label>
        <label>Full name
          <input value={form.fullName} onChange={set('fullName')} placeholder="Your full name" autoComplete="name" required />
        </label>
        <label>Department
          <input value={form.department} onChange={set('department')} placeholder="Computer Science" />
        </label>
        <label>Email
          <input type="email" value={form.email} onChange={set('email')} placeholder="you@college.ac.in" autoComplete="email" />
        </label>
        <label>Phone
          <input value={form.phone} onChange={set('phone')} placeholder="9876543210" autoComplete="tel" />
        </label>
      </div>
      <h3 className="form-subhead">Vehicle details</h3>
      <div className="form-grid">
        <label>Vehicle number
          <input value={form.vehicleNumber} onChange={set('vehicleNumber')} placeholder="TN-38-AB-1234" />
        </label>
        <label>Vehicle model
          <input value={form.vehicleModel} onChange={set('vehicleModel')} placeholder="Tata Nexon EV" />
        </label>
        <label>Fuel type
          <select value={form.fuelType} onChange={set('fuelType')}>
            <option value="EV">EV (electric)</option>
            <option value="PETROL">Petrol</option>
            <option value="DIESEL">Diesel</option>
            <option value="HYBRID">Hybrid</option>
          </select>
        </label>
        <label>Vehicle type
          <select value={form.vehicleCategory} onChange={set('vehicleCategory')}>
            <option value="FOUR_WHEELER">Four-wheeler (car)</option>
            <option value="TWO_WHEELER">Two-wheeler (bike)</option>
          </select>
        </label>
      </div>
      <div className="form-grid">
        <label>Password
          <input type="password" value={form.password} onChange={set('password')} placeholder="At least 6 characters" autoComplete="new-password" required />
        </label>
        <label>Confirm password
          <input type="password" value={form.confirmPassword} onChange={set('confirmPassword')} placeholder="Type it again" autoComplete="new-password" required />
        </label>
      </div>
      {formError && <p className="form-error" role="alert">{formError}</p>}
      <button className="primary big" type="submit" disabled={busy}>
        {busy ? 'Creating account…' : 'Register & enter app'}
      </button>
      <p className="muted">Already registered? <button type="button" className="link-button" onClick={onBackToLogin}>Login here</button></p>
    </form>
  );
}

function Profile({ user, mode, busy, onSave }) {
  const [form, setForm] = useState(null);
  const [editing, setEditing] = useState(false);
  const [formError, setFormError] = useState('');

  // Start (or restart) the form from the latest saved user details.
  useEffect(() => {
    if (!editing) {
      setForm({
        fullName: user.name || '', email: user.email || '', phone: user.phone || '',
        department: user.department || '', vehicleNumber: user.vehicleNumber || '',
        vehicleModel: user.vehicleModel || '', fuelType: user.fuelType || 'PETROL',
        vehicleCategory: user.vehicleCategory || 'FOUR_WHEELER',
        accessiblePermit: !!user.accessiblePermit
      });
    }
  }, [user, editing]);

  if (!form) return null;
  const set = (key) => (e) => setForm((prev) => ({ ...prev, [key]: e.target.value }));

  async function submit(e) {
    e.preventDefault();
    if (!form.fullName.trim()) {
      setFormError('Full name cannot be empty.');
      return;
    }
    setFormError('');
    const saved = await onSave({
      fullName: form.fullName.trim(), email: form.email.trim() || null,
      phone: form.phone.trim() || null, department: form.department.trim() || null,
      vehicleNumber: form.vehicleNumber.trim().toUpperCase() || null,
      vehicleModel: form.vehicleModel.trim() || null,
      fuelType: form.fuelType, vehicleCategory: form.vehicleCategory,
      accessiblePermit: !!form.accessiblePermit
    });
    if (saved) setEditing(false);
  }

  return (
    <section>
      <div className="section-head">
        <div>
          <h1>My profile</h1>
          <p>{mode === 'live'
            ? 'Saved in the backend database · campus ID and role cannot be changed'
            : 'Demo mode — changes stay on this screen only'}</p>
        </div>
        {!editing && <button className="primary" onClick={() => setEditing(true)}>Edit profile</button>}
      </div>
      <div className="two-col profile-grid">
        <div className="card">
          <div className="profile-head">
            <span className="profile-avatar">{(user.name || '?').trim().charAt(0).toUpperCase()}</span>
            <div>
              <h2>{user.name}</h2>
              <p className="muted">{user.campusId} · {user.role}</p>
            </div>
            <span className="pill available">{user.greenPoints} Green Points</span>
          </div>
          <dl className="profile-list">
            <div><dt>Campus ID</dt><dd>{user.campusId}</dd></div>
            <div><dt>Role</dt><dd>{user.role}</dd></div>
            <div><dt>Department</dt><dd>{user.department || '—'}</dd></div>
            <div><dt>Email</dt><dd>{user.email || '—'}</dd></div>
            <div><dt>Phone</dt><dd>{user.phone || '—'}</dd></div>
            <div><dt>Vehicle</dt><dd>{user.vehicle}</dd></div>
            <div><dt>Fuel / type</dt><dd>{user.vehicleNumber ? `${user.fuelType} · ${user.vehicleCategory === 'TWO_WHEELER' ? 'Two-wheeler' : 'Four-wheeler'}` : '—'}</dd></div>
            <div><dt>Accessible bay</dt><dd>{user.accessiblePermit ? '♿ Yes — I need an accessible bay' : 'No'}</dd></div>
          </dl>
        </div>
        <form className="card auth-form" onSubmit={submit}>
          <h2>{editing ? 'Edit details' : 'Details'}</h2>
          <div className="form-grid">
            <label>Full name
              <input value={form.fullName} onChange={set('fullName')} disabled={!editing} required />
            </label>
            <label>Department
              <input value={form.department} onChange={set('department')} disabled={!editing} placeholder="Computer Science" />
            </label>
            <label>Email
              <input type="email" value={form.email} onChange={set('email')} disabled={!editing} placeholder="you@college.ac.in" />
            </label>
            <label>Phone
              <input value={form.phone} onChange={set('phone')} disabled={!editing} placeholder="9876543210" />
            </label>
          </div>
          <h3 className="form-subhead">Vehicle</h3>
          <div className="form-grid">
            <label>Vehicle number
              <input value={form.vehicleNumber} onChange={set('vehicleNumber')} disabled={!editing} placeholder="TN-38-AB-1234" />
            </label>
            <label>Vehicle model
              <input value={form.vehicleModel} onChange={set('vehicleModel')} disabled={!editing} placeholder="Tata Nexon EV" />
            </label>
            <label>Fuel type
              <select value={form.fuelType} onChange={set('fuelType')} disabled={!editing}>
                <option value="EV">EV (electric)</option>
                <option value="PETROL">Petrol</option>
                <option value="DIESEL">Diesel</option>
                <option value="HYBRID">Hybrid</option>
              </select>
            </label>
            <label>Vehicle type
              <select value={form.vehicleCategory} onChange={set('vehicleCategory')} disabled={!editing}>
                <option value="FOUR_WHEELER">Four-wheeler (car)</option>
                <option value="TWO_WHEELER">Two-wheeler (bike)</option>
              </select>
            </label>
          </div>
          <label className="bundle">
            <input type="checkbox" checked={!!form.accessiblePermit} disabled={!editing}
              onChange={(e) => setForm((prev) => ({ ...prev, accessiblePermit: e.target.checked }))} />
            <span><strong>I need an accessible bay ♿</strong><small>Only switch this on if you need an accessible bay. Accessible bays can be booked only by users with this on, so they stay free for the people they are reserved for.</small></span>
          </label>
          {editing && <p className="muted">Clear the vehicle number to remove the saved vehicle. Campus ID ({user.campusId}) and role ({user.role}) stay fixed.</p>}
          {formError && <p className="form-error" role="alert">{formError}</p>}
          {editing && (
            <div className="actions">
              <button className="primary" type="submit" disabled={busy}>{busy ? 'Saving…' : 'Save profile'}</button>
              <button className="ghost" type="button" disabled={busy}
                onClick={() => { setEditing(false); setFormError(''); }}>Cancel</button>
            </div>
          )}
        </form>
      </div>
    </section>
  );
}

function Home({ user, zones, chargers, totals, mode, go, recommendation, onBookRecommended, prediction, predictionSource, green }) {
  const freeChargers = chargers.filter((c) => c.status === 'AVAILABLE').length;
  const blockA = zones[0];
  return (
    <section>
      <div className="hero card">
        <div>
          <h1>Good day, {user.name.split(' ')[0]}</h1>
          <p>{user.department} · {user.vehicle}</p>
          <p><span className="live-dot" /> {totals.available} parking slots and {freeChargers} EV chargers free right now{mode === 'live' ? ' · live backend data' : ' · demo data'}</p>
          <div className="actions">
            <button className="primary" onClick={() => go('parking', blockA?.id)}>Book a slot</button>
            <button className="ghost light" onClick={() => go('ev')}>Book EV charging</button>
          </div>
        </div>
        <div className="points">
          <small>🌿 Green Points{green ? ` · ${green.level} level` : ''}</small>
          <strong>{green ? green.greenPoints : user.greenPoints}</strong>
          <span>{green && green.rank
            ? `Rank #${green.rank} of ${green.totalRankedUsers} on campus · ≈${green.co2SavedKg} kg CO₂ saved (est.)`
            : 'Earn more with solar-hour EV charging'}</span>
        </div>
      </div>

      <div className="bundle-banner card">
        <div><h2>Park + Charge bundle</h2><p>Reserve a Block A EV bay and charger together. Tell us your departure time and we schedule charging for the cheapest, greenest window.</p></div>
        <button className="primary" onClick={() => go('parking', blockA?.id)}>Try the bundle</button>
      </div>

      <h2 className="subhead">Zones right now</h2>
      <div className="zone-grid">
        {zones.map((zone) => {
          const s = zoneStats(zone);
          return (
            <button className="card zone-card" key={zone.id} onClick={() => go('parking', zone.id)}>
              <div className="charger-head"><strong>{zone.name}</strong><span className="pill available">{s.available}/{s.total} free</span></div>
              <p>{zone.description}</p>
              <div className="progress"><span style={{ width: `${s.occupancy}%` }} /></div>
              <small>{s.occupancy}% full · {money(zone.hourlyRate)}/hr · peak {money(zone.peakRate)}/hr</small>
              {(() => {
                const pred = prediction?.zones.find((z) => z.zoneId === zone.id);
                return pred ? (
                  <small className="pred-chip">
                    🔮 Next hour ({prediction.nextHourLabel}): ≈{pred.predictedFreeNextHour} free · {pred.trend.toLowerCase()}
                  </small>
                ) : null;
              })()}
            </button>
          );
        })}
      </div>

      <PredictionCard prediction={prediction} sourceLabel={predictionSource} />

      <div className="two-col">
        <GreenCard green={green} mode={mode} onEarn={() => go('ev')} />
        <RecommendationCard recommendation={recommendation} mode={mode}
          backendLive={mode === 'live'} busy={false} onBook={onBookRecommended} compact />
      </div>
    </section>
  );
}

/**
 * Smart slot recommendation card. In LIVE mode the pick, score and reason
 * come from the backend (GET /api/parking/recommendation); in DEMO mode the
 * same rules run on sample data and the card says so.
 */
function RecommendationCard({ recommendation, mode, backendLive, onBook, compact = false, busy = false }) {
  const sourceLabel = mode === 'live'
    ? (backendLive ? '🟢 LIVE pick from backend data' : '🔴 Last live pick — backend connection lost')
    : '🟡 DEMO sample pick — start the backend for a live recommendation';
  if (!recommendation) {
    return (
      <div className="card recommendation">
        <div className="charger-head"><h2>⭐ Smart recommendation</h2><span className="pill">{sourceLabel}</span></div>
        <p className="muted">Loading your smart pick…</p>
      </div>
    );
  }
  if (!recommendation.available) {
    return (
      <div className="card recommendation">
        <div className="charger-head"><h2>⭐ Smart recommendation</h2><span className="pill">{sourceLabel}</span></div>
        <p>{recommendation.reason}</p>
        {recommendation.basedOn && <p className="muted">{recommendation.basedOn}</p>}
      </div>
    );
  }
  return (
    <div className="card recommendation">
      <div className="charger-head">
        <h2>⭐ Smart recommendation</h2>
        <span className="pill available">Score {recommendation.score}</span>
      </div>
      <p className="recommendation-pick">
        <strong>{recommendation.zoneName} · Slot {recommendation.slotCode}</strong>
        {recommendation.slotType === 'EV' && <span className="pill available">EV bay</span>}
        {recommendation.slotType === 'STAFF_RESERVED' && <span className="pill booked">Staff bay</span>}
      </p>
      <p>{recommendation.reason}</p>
      <p className="muted">
        {recommendation.zoneAvailableSlots}/{recommendation.zoneTotalSlots} free in {recommendation.zoneName}
        {' · '}{recommendation.distance} away · {money(recommendation.hourlyRate)}/hr
      </p>
      {recommendation.basedOn && <p className="muted">{recommendation.basedOn}</p>}
      <p className="muted">{sourceLabel}</p>
      <div className="actions">
        <button className="primary" disabled={busy} onClick={() => onBook(recommendation)}>
          Book slot {recommendation.slotCode}
        </button>
        {!compact && (recommendation.alternatives || []).map((alt) => (
          <button key={alt.slotCode} className="ghost" disabled={busy} onClick={() => onBook(alt)}>
            Alternative: {alt.zoneName} {alt.slotCode} · {money(alt.hourlyRate)}/hr
          </button>
        ))}
      </div>
    </div>
  );
}

/** One zone's slot grid, used for both the All-zones and single-zone views. */
function ZoneSection({ zone, onlyAvailable, selectedSlot, tappedSlotCode, recommendedSlotCode, onSelect, onUnavailable }) {
  const stats = zoneStats(zone);
  const visibleSlots = zone.slots.filter((slot) => !onlyAvailable || slot.status === 'AVAILABLE');
  return (
    <div className="card zone-section">
      <div className="zone-meta">
        <div>
          <h2>{zone.name}</h2>
          <p>{zone.description} · {zone.distance} · {stats.available}/{stats.total} free</p>
        </div>
        <div className="rate">{money(zone.hourlyRate)}/hr<small>peak {money(zone.peakRate)}/hr · {stats.occupancy}% full now</small></div>
      </div>
      <div className="legend">
        <span><i className="sw available" />Available</span><span><i className="sw booked" />Booked</span>
        <span><i className="sw occupied" />Occupied</span><span><i className="sw maintenance" />Maintenance</span>
        <span>⚡ EV bay</span><span>♿ Accessible</span><span>⭐ Smart pick</span>
        <span>Tap a green slot to book · tap any other slot to see why it is blocked</span>
      </div>
      {visibleSlots.length === 0 ? (
        <p className="hint amber">
          {stats.available === 0
            ? `${zone.name} is full right now (${stats.available}/${stats.total} free). Try another zone filter above.`
            : `No slots match this filter in ${zone.name}.`}
        </p>
      ) : (
        <div className="slot-grid">
          {visibleSlots.map((slot) => (
            <button key={slot.code}
              className={`slot ${slot.status.toLowerCase()} ${selectedSlot?.code === slot.code ? 'selected' : ''} ${tappedSlotCode === slot.code ? 'tapped' : ''} ${recommendedSlotCode === slot.code ? 'recommended' : ''}`}
              aria-label={`Slot ${slot.code}, ${slot.status.toLowerCase()}`}
              onClick={() => (slot.status === 'AVAILABLE' ? onSelect(slot) : onUnavailable(slot))}>
              <strong>{recommendedSlotCode === slot.code ? '⭐ ' : ''}{slot.type === 'EV' ? '⚡ ' : slot.type === 'ACCESSIBLE' ? '♿ ' : ''}{slot.code}</strong>
              <small>{slot.type === 'EV' ? 'EV bay' : slot.type === 'ACCESSIBLE' ? 'Accessible' : slot.type === 'STAFF_RESERVED' ? 'Staff' : slot.status}</small>
            </button>
          ))}
        </div>
      )}
    </div>
  );
}


/**
 * Visual campus slot map: the four zones positioned like a real campus
 * layout (Block A + Library on top, Block B + Hostel below, main road in
 * the middle, main gate at the bottom). Every slot is a coloured parking
 * bay — green available, amber booked, red occupied, grey maintenance —
 * fed by the same live/demo zone data as the list, so SSE/polling/demo
 * updates recolour the map instantly. Tap green = booking sheet;
 * tap any other colour = clear reason why it is blocked.
 */
const MAP_LAYOUT = [
  { code: 'BLOCK_A', area: 'blocka', icon: '🏫', building: 'Block A building' },
  { code: 'LIBRARY', area: 'library', icon: '📚', building: 'Central Library' },
  { code: 'BLOCK_B', area: 'blockb', icon: '🏢', building: 'Block B building' },
  { code: 'HOSTEL', area: 'hostel', icon: '🏠', building: 'Hostel blocks' }
];

function CampusMap({ zones, prediction, selectedSlot, tappedSlotCode, recommendedSlotCode, onSelect, onUnavailable }) {
  const byCode = Object.fromEntries(zones.map((z) => [z.code, z]));
  // Place by zone code; if a code ever changes on the backend, fall back to
  // zone order so the bays still render instead of an empty map.
  const used = new Set();
  const placed = MAP_LAYOUT.map((spot, i) => {
    const zone = byCode[spot.code] && !used.has(byCode[spot.code].id)
      ? byCode[spot.code]
      : zones.find((z, zi) => zi >= i && !used.has(z.id)) || zones.find((z) => !used.has(z.id));
    if (zone) used.add(zone.id);
    return { ...spot, zone };
  }).filter((spot) => spot.zone);
  const extras = zones.filter((z) => !used.has(z.id));
  return (
    <div className="card campus-map-card">
      <div className="charger-head">
        <h2>🗺️ Campus slot map</h2>
        <span className="pill available">Tap a green slot to book</span>
      </div>
      <div className="legend map-legend">
        <span><i className="sw available" />Available</span>
        <span><i className="sw booked" />Booked</span>
        <span><i className="sw occupied" />Occupied</span>
        <span><i className="sw maintenance" />Maintenance</span>
        <span>⚡ EV bay</span><span>♿ Accessible</span><span>🛵 Two-wheeler</span><span>⭐ Smart pick</span>
      </div>
      <div className="campus-map" role="group" aria-label="Campus parking map">
        {placed.map(({ area, icon, building, zone }) => {
          const stats = zoneStats(zone);
          const pred = prediction?.zones.find((z) => z.zoneId === zone.id);
          return (
            <section key={zone.id} className={`map-zone map-${area}`} aria-label={`${zone.name} parking`}>
              <header className="map-zone-head">
                <div>
                  <strong>{icon} {zone.name}</strong>
                  <small>{building} · {zone.distance} from gate</small>
                </div>
                <span className={`pill ${stats.available ? 'available' : 'maintenance'}`}>
                  {stats.available}/{stats.total} free · {stats.occupancy}% full
                </span>
              </header>
              <div className="progress map-progress" aria-hidden="true">
                <span style={{ width: `${stats.occupancy}%` }} />
              </div>
              {pred && (
                <p className="map-pred">🔮 Next hour ≈{pred.predictedFreeNextHour} free · {pred.trend.toLowerCase()}</p>
              )}
              <div className="map-slots">
                {zone.slots.map((slot) => (
                  <button key={slot.code} type="button"
                    className={`map-slot ${slot.status.toLowerCase()} ${selectedSlot?.code === slot.code ? 'selected' : ''} ${tappedSlotCode === slot.code ? 'tapped' : ''} ${recommendedSlotCode === slot.code ? 'recommended' : ''}`}
                    title={`${slot.code} · ${slot.status}${slot.type !== 'STANDARD' ? ` · ${slot.type}` : ''}`}
                    aria-label={`Slot ${slot.code} in ${zone.name}, ${slot.status.toLowerCase()}${slot.type === 'EV' ? ', EV bay' : slot.type === 'ACCESSIBLE' ? ', accessible bay' : ''}`}
                    onClick={() => (slot.status === 'AVAILABLE' ? onSelect(slot, zone) : onUnavailable(slot, zone))}>
                    <span className="map-slot-icon">
                      {recommendedSlotCode === slot.code ? '⭐' : slot.type === 'EV' ? '⚡' : slot.type === 'ACCESSIBLE' ? '♿' : slot.type === 'STAFF_RESERVED' ? 'S' : slot.vehicleCategory === 'TWO_WHEELER' ? '🛵' : '🚗'}
                    </span>
                    <span className="map-slot-code">{slot.code}</span>
                  </button>
                ))}
              </div>
            </section>
          );
        })}
        <div className="map-road map-road-v map-road-v1" aria-hidden="true"><span>Main road</span></div>
        <div className="map-road map-road-v map-road-v2" aria-hidden="true"><span>Main road</span></div>
        <div className="map-road map-road-h" aria-hidden="true"><span>Ring road</span></div>
        <div className="map-gate" aria-hidden="true">🚪 Main gate · Security check · QR pass scan</div>
      </div>
      {extras.length > 0 && (
        <p className="muted">Also on campus: {extras.map((z) => `${z.name} (${zoneStats(z).available} free)`).join(' · ')}</p>
      )}
      <p className="muted">Colours update live with every booking, check-in and check-out. Tap a booked, occupied or maintenance slot and the app tells you why it cannot be booked.</p>
    </div>
  );
}

/**
 * Next-hour availability prediction per zone, with trend + confidence.
 * LIVE values come from GET /api/parking/prediction; DEMO values use the
 * same explainable model on sample data and are labelled as demo.
 */
function PredictionCard({ prediction, sourceLabel }) {
  if (!prediction) return null;
  const trendIcon = { FILLING: '📈 Filling up', EASING: '📉 Freeing up', STABLE: '➡️ Steady' };
  return (
    <div className="card prediction-card">
      <div className="charger-head">
        <h2>🔮 Availability prediction — next hour ({prediction.nextHourLabel})</h2>
        <span className="pill">{sourceLabel}</span>
      </div>
      <div className="prediction-grid">
        {prediction.zones.map((z) => (
          <article key={z.zoneId} className="prediction-zone">
            <div className="charger-head">
              <strong>{z.zoneName}</strong>
              <span className={`pill ${z.trend === 'FILLING' ? 'booked' : 'available'}`}>{trendIcon[z.trend] || z.trend}</span>
            </div>
            <p className="prediction-number">≈{z.predictedFreeNextHour} <small>free of {z.totalSlots} · now {z.availableNow} free</small></p>
            <div className="progress" aria-hidden="true"><span style={{ width: `${z.predictedOccupancyPercent}%` }} /></div>
            <small>{z.predictedOccupancyPercent}% full expected · {z.confidence.toLowerCase()} confidence</small>
            <p className="muted">{z.reason}</p>
          </article>
        ))}
      </div>
      <p className="muted">{prediction.modelNote}</p>
    </div>
  );
}

/**
 * Green Points + eco impact: level progress, campus rank, CO2 saved
 * estimate from completed charging, and the top-5 leaderboard.
 * LIVE from GET /api/green/summary; DEMO mirrors it on sample data.
 */
function GreenCard({ green, mode, onEarn }) {
  if (!green) return null;
  const progress = green.nextLevelAt > 0
    ? Math.min(100, Math.round((green.greenPoints / green.nextLevelAt) * 100)) : 100;
  return (
    <div className="card green-card">
      <div className="charger-head">
        <h2>🌿 Green Points &amp; eco impact</h2>
        <span className="pill available">{green.level} level</span>
      </div>
      <p className="green-number">{green.greenPoints} <small>points{green.rank ? ` · rank #${green.rank} of ${green.totalRankedUsers}` : ''}</small></p>
      <div className="progress" aria-hidden="true"><span style={{ width: `${progress}%` }} /></div>
      <small>{green.pointsToNextLevel > 0
        ? `${green.pointsToNextLevel} points to the next level (${green.nextLevelAt} pts)`
        : 'Top level reached — keep charging green!'}</small>
      <div className="eco-grid">
        <div><strong>≈{green.co2SavedKg} kg</strong><small>CO₂ saved (est.)</small></div>
        <div><strong>{Number(green.energyChargedKwh).toFixed(1)} kWh</strong><small>charged (completed)</small></div>
        <div><strong>+60 pts</strong><small>solar-hour charging 11 AM–3 PM</small></div>
      </div>
      <p className="muted">CO₂ estimate = completed charging kWh × 0.55 kg saved per kWh vs a petrol car. EV charging earns 25 points, 60 in solar hours.</p>
      <h3 className="green-board-title">🏆 Campus leaderboard{mode === 'demo' ? ' (demo)' : ''}</h3>
      {green.leaderboard.map((row, i) => (
        <div className={`leader-row ${row.me ? 'me' : ''}`} key={row.campusId}>
          <span>{i === 0 ? '🥇' : i === 1 ? '🥈' : i === 2 ? '🥉' : `#${i + 1}`} {row.name}{row.me ? ' (you)' : ''}</span>
          <strong>{row.greenPoints} pts</strong>
        </div>
      ))}
      <div className="actions"><button className="primary" onClick={onEarn}>Earn points — book EV charging</button></div>
    </div>
  );
}

function BookingSheet({ title, date, setDate, startTime, setStartTime, duration, setDuration, isPeak, isSolar, extra, price, priceNote, onConfirm, onClose, busy }) {
  // The sheet renders below the map/list the user just tapped — scroll it
  // into view so selecting a slot visibly does something (31 Dec audit).
  const sheetRef = useRef(null);
  useEffect(() => {
    sheetRef.current?.scrollIntoView({ behavior: 'smooth', block: 'center' });
  }, [title]);
  return (
    <div className="card sheet" ref={sheetRef}>
      <div className="charger-head"><h2>{title}</h2><button className="ghost small" disabled={busy} onClick={onClose}>Close</button></div>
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
        <button className="primary big" onClick={onConfirm} disabled={busy}>{busy ? 'Booking…' : 'Confirm & pay'}</button>
      </div>
      <p className="muted">No-show protection: if you do not check in within 15 minutes, the booking is released automatically and the slot becomes free for others.</p>
    </div>
  );
}

function Admin({ zones, chargers, totals, summary, faultReports = [], busy, busyAction = '', onResolveFault }) {
  const occupancy = totals.total ? Math.round(((totals.total - totals.available) / totals.total) * 100) : 0;
  const live = Boolean(summary);
  const peakHours = live
    ? (summary.peakHours || []).map((h) => ({
        label: `${h.hour % 12 === 0 ? 12 : h.hour % 12} ${h.hour < 12 ? 'AM' : 'PM'}`,
        value: h.bookings
      }))
    : adminStats.peakHours;
  const peakMax = Math.max(1, ...peakHours.map((h) => h.value));
  return (
    <section>
      <div className="section-head"><div><h1>Admin dashboard</h1><p>{live ? 'Live numbers from the backend database' : 'Demo numbers — start the backend for live admin stats'}</p></div></div>
      <div className="stat-grid">
        <div className="card stat"><small>Occupancy now</small><strong>{occupancy}%</strong><span>{totals.available} of {totals.total} slots free</span></div>
        <div className="card stat"><small>Revenue today</small><strong>{money(live ? summary.revenueToday : adminStats.revenueToday)}</strong><span>{live ? summary.bookingsToday : adminStats.bookingsToday} bookings</span></div>
        <div className="card stat"><small>{live ? 'Energy delivered' : 'EV sessions today'}</small><strong>{live ? `${Number(summary.totalEnergyKwh || 0)} kWh` : adminStats.chargingSessions}</strong><span>{live ? 'completed charging sessions' : `${adminStats.energyKwh} kWh delivered`}</span></div>
        <div className="card stat"><small>Chargers available</small><strong>{chargers.filter((c) => c.status === 'AVAILABLE').length}/{chargers.length}</strong><span>{chargers.filter((c) => c.status === 'MAINTENANCE').length} under maintenance</span></div>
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
          <h2>{live ? 'Bookings by start hour' : 'Peak hours today'}</h2>
          {peakHours.length === 0
            ? <p className="muted">No bookings yet today — bars will appear as bookings are made.</p>
            : (
              <div className="bars">
                {peakHours.map((h) => (
                  <div className="bar-wrap" key={h.label}><span className="bar" style={{ height: `${Math.max(4, (h.value / peakMax) * 100)}%` }} title={`${h.label}: ${h.value}`} /><small>{h.label}</small></div>
                ))}
              </div>
            )}
          <p className="muted">Peak is 9–10 AM. Dynamic pricing is active for Block A and Block B during 9–11 AM.</p>
        </div>
      </div>
      <div className="card">
        <h2>Charger fault reports ({faultReports.filter((r) => r.status === 'OPEN').length} open)</h2>
        {faultReports.length === 0 && <p className="muted">No fault reports yet. Students and staff report faults from the EV Charge page.</p>}
        {faultReports.map((report) => (
          <div key={report.id} className="admin-zone">
            <div className="charger-head">
              <span><strong>{report.chargerCode}</strong> · {report.zoneName} · {faultLabel(report.faultType)}</span>
              <span className={`pill ${report.status.toLowerCase()}`}>{report.status}</span>
            </div>
            <p>{report.description}</p>
            <small>Reported by {report.reportedByCampusId} · {formatDateTime(report.createdAt)}
              {report.status === 'RESOLVED' ? ` · ${report.resolutionNote || 'Resolved'}` : ''}</small>
            {report.status === 'OPEN' && (
              <div className="actions">
                <button className="primary small" disabled={busy} onClick={() => onResolveFault(report)}>
                  {busyAction === `fault-${report.id}` ? 'Resolving…' : 'Mark resolved · charger available'}
                </button>
              </div>
            )}
          </div>
        ))}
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
