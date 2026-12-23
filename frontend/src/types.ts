export type Role = 'PATIENT' | 'DOCTOR' | 'ADMIN'

export interface Me {
  id: number
  email: string
  fullName: string
  role: Role
  phone: string | null
  gender: string | null
  dateOfBirth: string | null
  addressLine1: string | null
  addressLine2: string | null
  doctorApprovalStatus: 'PENDING' | 'APPROVED' | 'REJECTED' | null
}

export interface TokenResponse { accessToken: string; tokenType: string; expiresInSeconds: number; user: Me }

export interface Page<T> { content: T[]; page: number; size: number; totalElements: number; totalPages: number }

export interface Specialty { id: number; name: string }

export interface DoctorSummary {
  id: number; name: string; specialty: string; degree: string; experienceYears: number
  consultationFee: number; currency: string; imageUrl: string | null; acceptingAppointments: boolean
}

export interface DoctorDetail extends DoctorSummary {
  specialtyId: number; about: string; addressLine1: string | null; addressLine2: string | null; timezone: string
}

export interface Slot { startAt: string; endAt: string }
export interface Availability { doctorId: number; timezone: string; slots: Slot[] }

export type AppointmentStatus = 'PENDING_PAYMENT' | 'CONFIRMED' | 'CANCELLED' | 'COMPLETED' | 'NO_SHOW' | 'EXPIRED'
export type PaymentStatus = 'CREATED' | 'PENDING' | 'AUTHORIZED' | 'CAPTURED' | 'FAILED' | 'REFUND_PENDING' | 'REFUND_FAILED' | 'REFUNDED'

export interface Appointment {
  id: number; doctorId: number; doctorName: string; doctorSpecialty: string; doctorImageUrl: string | null
  doctorTimezone: string; patientId: number; patientName: string; startAt: string; endAt: string
  status: AppointmentStatus; reason: string | null; fee: number; currency: string; expiresAt: string | null
  paymentStatus: PaymentStatus | null; rescheduleCount: number; cancelledAt: string | null
  cancellationReason: string | null; createdAt: string
}

export interface Payment {
  id: number; appointmentId: number; provider: string; providerOrderId: string | null
  amount: number; currency: string; status: PaymentStatus; refundedAt: string | null; updatedAt: string
  checkoutKey: string | null; checkoutUrl: string | null
}

export interface ScheduleRule { weekday: number; startTime: string; endTime: string; slotDurationMinutes: number }
export interface WeeklySchedule { timezone: string; rules: ScheduleRule[]; appointmentsOutsideHours: number }
export interface ScheduleExceptionDto { id: number; startAt: string; endAt: string; type: 'LEAVE' | 'BLOCKED' | 'HOLIDAY'; reason: string | null; bookedAppointments: number }

export interface DoctorAdminView {
  id: number; name: string; email: string; specialty: string; degree: string; experienceYears: number
  licenseReference: string; consultationFee: number; approvalStatus: 'PENDING' | 'APPROVED' | 'REJECTED'
  acceptingAppointments: boolean; imageUrl: string | null
}

export interface UserAdminView {
  id: number; fullName: string; email: string; role: Role; status: 'ACTIVE' | 'DISABLED'
  createdAt: string; disabledAt: string | null; erasedAt: string | null; upcomingAppointments: number
}

export interface BookingPolicy { paymentHoldMinutes: number; cancellationCutoffHours: number; maxReschedules: number }

export interface AuditEvent { id: number; actorId: number | null; action: string; entityType: string; entityId: number | null; metadata: string | null; createdAt: string }

export interface Dashboard {
  patients: number; approvedDoctors: number; pendingDoctors: number
  confirmedAppointments: number; pendingPaymentAppointments: number; completedAppointments: number
}

export interface NotificationDto { id: number; type: string; message: string; read: boolean; createdAt: string }

export type JobState = 'WAITING' | 'OK' | 'FAILED' | 'STUCK'

export interface SystemStatus {
  status: string; components: Record<string, string>; startedAt: string
  jobs: { name: string; state: JobState; lastStartedAt: string | null; error: string | null }[]
  requests: {
    succeeded: number; clientErrors: number; serverErrors: number; p50Ms: number | null; p95Ms: number | null
    minutes: { start: string; succeeded: number; clientErrors: number; serverErrors: number; p95Ms: number | null }[]
  }
  endpoints: { method: string; route: string; count: number; serverErrors: number; averageMs: number }[]
  resources: { heapUsedBytes: number; heapMaxBytes: number; dbConnectionsActive: number; dbConnectionsMax: number }
  /** Null while the database is down. */
  queues: { emailsDue: number; emailsFailed: number; messagesDue: number; messagesFailed: number; refundsPending: number; refundsFailed: number } | null
  last24h: Record<string, number> | null
  /** Outcome -> count since the last restart. */
  business: { bookings: Record<string, number>; bookingAverageMs: number; payments: Record<string, number>; webhooks: Record<string, number> }
}
