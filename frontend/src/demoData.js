const slotPattern = [
  'OCCUPIED', 'AVAILABLE', 'AVAILABLE', 'BOOKED', 'AVAILABLE', 'OCCUPIED',
  'AVAILABLE', 'AVAILABLE', 'MAINTENANCE', 'BOOKED', 'AVAILABLE', 'OCCUPIED',
  'AVAILABLE', 'BOOKED', 'AVAILABLE', 'AVAILABLE', 'OCCUPIED', 'AVAILABLE',
  'AVAILABLE', 'AVAILABLE', 'BOOKED', 'OCCUPIED', 'AVAILABLE', 'AVAILABLE'
];

function makeSlots(prefix, count, offset = 0, evEvery = 0) {
  return Array.from({ length: count }, (_, i) => {
    const type = evEvery && (i + 1) % evEvery === 0 ? 'EV' : i % 9 === 0 ? 'ACCESSIBLE' : 'STANDARD';
    return {
      id: `${prefix}-${String(i + 1).padStart(2, '0')}`,
      code: `${prefix}-${String(i + 1).padStart(2, '0')}`,
      status: slotPattern[(i + offset) % slotPattern.length],
      type,
      // EV charging bays are car-sized, matching the backend seed data.
      vehicleCategory: i % 5 === 0 && type !== 'EV' ? 'TWO_WHEELER' : 'FOUR_WHEELER'
    };
  });
}

export const demoZones = [
  {
    id: 1, code: 'BLOCK_A', name: 'Block A', description: 'Main academic block · 2 min walk to CSE labs',
    distance: '120 m', hourlyRate: 20, peakRate: 30, predictedFull: 78,
    slots: makeSlots('A', 24, 0, 6)
  },
  {
    id: 2, code: 'BLOCK_B', name: 'Block B', description: 'ECE / Mechanical block · near the canteen',
    distance: '260 m', hourlyRate: 20, peakRate: 30, predictedFull: 64,
    slots: makeSlots('B', 20, 5, 5)
  },
  {
    id: 3, code: 'LIBRARY', name: 'Library', description: 'Central library and auditorium side',
    distance: '340 m', hourlyRate: 15, peakRate: 25, predictedFull: 52,
    slots: makeSlots('L', 18, 9, 6)
  },
  {
    id: 4, code: 'HOSTEL', name: 'Hostel', description: 'Boys and girls hostel parking · overnight allowed',
    distance: '520 m', hourlyRate: 10, peakRate: 15, predictedFull: 41,
    slots: makeSlots('H', 22, 3, 4)
  }
];

export const demoChargers = [
  { id: 1, code: 'EV-A1', zone: 'Block A', connector: 'CCS2', powerKw: 60, status: 'AVAILABLE', pricePerKwh: 18, queue: 0 },
  { id: 2, code: 'EV-A2', zone: 'Block A', connector: 'Type 2', powerKw: 22, status: 'CHARGING', pricePerKwh: 15, queue: 1, battery: 72, minutesLeft: 18 },
  { id: 3, code: 'EV-B1', zone: 'Block B', connector: 'CCS2', powerKw: 60, status: 'AVAILABLE', pricePerKwh: 18, queue: 0 },
  { id: 4, code: 'EV-L1', zone: 'Library', connector: 'Type 2', powerKw: 22, status: 'BOOKED', pricePerKwh: 15, queue: 0 },
  { id: 5, code: 'EV-H1', zone: 'Hostel', connector: 'Type 2', powerKw: 11, status: 'AVAILABLE', pricePerKwh: 12, queue: 0 },
  { id: 6, code: 'EV-H2', zone: 'Hostel', connector: 'CCS2', powerKw: 30, status: 'MAINTENANCE', pricePerKwh: 16, queue: 0 }
];

export const demoUsers = {
  'STU-2026-001': {
    campusId: 'STU-2026-001', name: 'Wilson', role: 'STUDENT', department: 'Computer Science',
    email: '', phone: '', vehicle: 'TN-38-EV-2026 · Tata Nexon EV',
    vehicleNumber: 'TN-38-EV-2026', vehicleModel: 'Tata Nexon EV',
    fuelType: 'EV', vehicleCategory: 'FOUR_WHEELER', accessiblePermit: false, greenPoints: 340, wallet: 500
  },
  'STF-2026-001': {
    campusId: 'STF-2026-001', name: 'Dr. Priya Sharma', role: 'STAFF', department: 'CSE Faculty',
    email: '', phone: '', vehicle: 'TN-38-AB-4411 · Hyundai i20',
    vehicleNumber: 'TN-38-AB-4411', vehicleModel: 'Hyundai i20',
    fuelType: 'PETROL', vehicleCategory: 'FOUR_WHEELER', accessiblePermit: false, greenPoints: 180, wallet: 750
  },
  'ADM-001': {
    campusId: 'ADM-001', name: 'Campus Admin', role: 'ADMIN', department: 'Estate Office',
    email: '', phone: '', vehicle: '—', vehicleNumber: '', vehicleModel: '',
    fuelType: 'PETROL', vehicleCategory: 'FOUR_WHEELER', accessiblePermit: false, greenPoints: 0, wallet: 0
  }
};

export const initialBookings = [
  {
    id: 'BKG-1042', type: 'PARKING', title: 'Block A · Slot A-07', date: 'Today', time: '09:00 – 13:00',
    status: 'ACTIVE', amount: 80, qr: 'CP-BKG-1042-A07'
  },
  {
    id: 'BKG-1037', type: 'EV', title: 'EV-A2 · Type 2 charger', date: 'Yesterday', time: '16:00 – 17:30',
    status: 'COMPLETED', amount: 216, qr: 'CP-BKG-1037-EVA2', detail: '14.4 kWh charged · +40 Green Points'
  }
];

export const initialPayments = [
  {
    id: 'demo-pay-1', bookingId: null, bookingCode: 'BKG-1037', amount: 216, fineAmount: 0,
    method: 'WALLET', status: 'SUCCESS', transactionId: 'TXN-DEMO1037', paidAt: 'Yesterday'
  }
];

export const initialNotifications = [
  { id: 1, title: 'Charging almost complete', message: 'EV-A2 will finish in about 18 minutes. Please move your vehicle after charging.', time: '10 min ago', read: false, tone: 'green' },
  { id: 2, title: 'Peak pricing from 9 AM', message: 'Block A and Block B parking is ₹30/hr during the 9–11 AM peak. Library stays at ₹25/hr.', time: '1 hr ago', read: false, tone: 'amber' },
  { id: 3, title: 'You earned 40 Green Points', message: 'Off-peak EV charging yesterday earned you 40 Green Points. You are #6 on the campus leaderboard.', time: 'Yesterday', read: true, tone: 'green' },
  { id: 4, title: 'Slot A-07 reserved', message: 'Your Block A slot is reserved until 13:00. Show the QR pass at the gate.', time: 'Yesterday', read: true, tone: 'blue' }
];

export const leaderboard = [
  { name: 'Ananya R.', id: 'STU-2026-014', points: 520 },
  { name: 'Karthik M.', id: 'STU-2026-032', points: 465 },
  { name: 'Dr. Priya Sharma', id: 'STF-2026-001', points: 410 },
  { name: 'Wilson', id: 'STU-2026-001', points: 340 }
];

export const adminStats = {
  revenueToday: 18450,
  bookingsToday: 326,
  chargingSessions: 48,
  energyKwh: 612,
  peakHours: [
    { label: '7 AM', value: 32 }, { label: '8 AM', value: 58 }, { label: '9 AM', value: 92 },
    { label: '10 AM', value: 88 }, { label: '11 AM', value: 71 }, { label: '12 PM', value: 64 },
    { label: '1 PM', value: 55 }, { label: '2 PM', value: 61 }, { label: '3 PM', value: 74 },
    { label: '4 PM', value: 83 }, { label: '5 PM', value: 69 }
  ]
};
