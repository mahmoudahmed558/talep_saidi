import { http } from './http'
import type { GradeLevel, UserAccountViewDto } from './types'
import { normalizeEgyptianPhone, toLatinDigits } from '@/lib/format'

export interface RegisterStudentPayload {
  phone: string
  fullName: string
  password: string
  gradeLevel: GradeLevel
  governorate: string
  parentPhone?: string
  email?: string
}

export interface StudentRegistrationResponseDto {
  userId: string
  maskedPhone: string
  status: string
  otpExpiresAt?: string
  resendCooldownSeconds?: number
}

export interface OtpDeliveryViewDto {
  maskedPhone?: string
  expiresAt?: string
  resendCooldownSeconds?: number
}

export interface DeviceViewDto {
  id: string
  label: string | null
  status: 'ACTIVE' | 'REVOKED'
  firstSeenAt: string
  lastSeenAt: string
}

export interface StudentAccountDeletionResponseDto {
  userId: string
  status: string
  deletedAt: string
}

export const accountApi = {
  registerStudent(payload: RegisterStudentPayload) {
    return http.post<StudentRegistrationResponseDto>(
      '/auth/register',
      {
        phone: normalizeEgyptianPhone(payload.phone),
        fullName: payload.fullName.trim(),
        password: payload.password,
        gradeLevel: payload.gradeLevel,
        governorate: payload.governorate,
        parentPhone: payload.parentPhone?.trim() ? normalizeEgyptianPhone(payload.parentPhone) : null,
        email: payload.email?.trim() || null,
      },
      { auth: false },
    )
  },

  verifyRegistrationOtp(phone: string, code: string) {
    return http.post<UserAccountViewDto>(
      '/auth/register/verify-otp',
      {
        phone: normalizeEgyptianPhone(phone),
        code: toLatinDigits(code).replace(/\D/g, ''),
      },
      { auth: false },
    )
  },

  resendRegistrationOtp(phone: string) {
    return http.post<OtpDeliveryViewDto>(
      '/auth/register/resend-otp',
      { phone: normalizeEgyptianPhone(phone) },
      { auth: false },
    )
  },

  forgotPassword(phone: string) {
    return http.post<OtpDeliveryViewDto>(
      '/auth/password/forgot',
      { phone: normalizeEgyptianPhone(phone) },
      { auth: false },
    )
  },

  resetPassword(phone: string, code: string, newPassword: string) {
    return http.post<void>(
      '/auth/password/reset',
      {
        phone: normalizeEgyptianPhone(phone),
        code: toLatinDigits(code).replace(/\D/g, ''),
        newPassword,
      },
      { auth: false },
    )
  },

  changePassword(currentPassword: string, newPassword: string) {
    return http.post<void>('/auth/change-password', {
      currentPassword,
      newPassword,
    })
  },

  listOwnDevices() {
    return http.get<DeviceViewDto[]>('/auth/devices')
  },

  deleteOwnStudentAccount(currentPassword: string, reason?: string) {
    return http.post<StudentAccountDeletionResponseDto>('/student/account/delete', {
      currentPassword,
      reason: reason?.trim() || undefined,
    })
  },
}
