import { z } from 'zod'
import { isEgyptianPhone, normalizeEgyptianPhone, passwordIssues, toLatinDigits } from './format'

const phoneField = z
  .string()
  .trim()
  .min(1, 'اكتب رقم الموبايل')
  .refine(isEgyptianPhone, 'رقم موبايل مصري غير صحيح (مثال: 01012345678)')

const passwordField = z.string().min(1, 'اكتب كلمة المرور')

const newPasswordField = z.string().superRefine((value, ctx) => {
  const issues = passwordIssues(value)
  if (issues.length > 0) {
    ctx.addIssue({
      code: z.ZodIssueCode.custom,
      message: 'كلمة المرور لازم تحتوي على: ' + issues.join('، '),
    })
  }
})

const otpCodeField = z
  .string()
  .transform((v) => toLatinDigits(v).replace(/\D/g, ''))
  .refine((v) => /^\d{6}$/.test(v), 'رمز التحقق مكوّن من ٦ أرقام')

export const loginSchema = z.object({
  phone: phoneField,
  password: passwordField,
})

export const registerSchema = z
  .object({
    fullName: z.string().trim().min(6, 'اكتب الاسم الثلاثي على الأقل').max(120, 'الاسم طويل جدًا'),
    phone: phoneField,
    password: newPasswordField,
    confirmPassword: z.string(),
    gradeLevel: z.enum(['SEC_1', 'SEC_2', 'SEC_3'], {
      errorMap: () => ({ message: 'اختار الصف الدراسي' }),
    }),
    governorate: z.string().min(1, 'اختار المحافظة'),
    parentPhone: z
      .string()
      .trim()
      .refine((v) => !v || isEgyptianPhone(v), 'رقم ولي الأمر غير صحيح'),
    email: z
      .string()
      .trim()
      .refine((v) => !v || /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(v), 'صيغة البريد الإلكتروني غير صحيحة'),
  })
  .superRefine((v, ctx) => {
    if (v.password !== v.confirmPassword) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        path: ['confirmPassword'],
        message: 'كلمتا المرور غير متطابقتين',
      })
    }
    if (v.parentPhone && normalizeEgyptianPhone(v.parentPhone) === normalizeEgyptianPhone(v.phone)) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        path: ['parentPhone'],
        message: 'رقم ولي الأمر لازم يختلف عن رقمك',
      })
    }
  })

export const otpSchema = z.object({
  code: otpCodeField,
})

export const forgotSchema = z.object({
  phone: phoneField,
})

export const resetSchema = z
  .object({
    phone: phoneField,
    code: otpCodeField,
    newPassword: newPasswordField,
    confirmPassword: z.string(),
  })
  .refine((v) => v.newPassword === v.confirmPassword, {
    path: ['confirmPassword'],
    message: 'كلمتا المرور غير متطابقتين',
  })

export const changePasswordSchema = z
  .object({
    currentPassword: passwordField,
    newPassword: newPasswordField,
    confirmPassword: z.string(),
  })
  .superRefine((v, ctx) => {
    if (v.newPassword !== v.confirmPassword) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        path: ['confirmPassword'],
        message: 'كلمتا المرور غير متطابقتين',
      })
    }
    if (v.newPassword && v.newPassword === v.currentPassword) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        path: ['newPassword'],
        message: 'اختار كلمة مرور مختلفة عن الحالية',
      })
    }
  })

export const deleteAccountSchema = z.object({
  currentPassword: passwordField,
  reason: z.string().trim().max(500, 'السبب طويل جدًا').optional(),
})

/** Runs a Zod schema and returns a flat `{ field: message }` map (first issue per field). */
export function validateSchema<T>(
  schema: z.ZodType<T>,
  data: unknown,
): { ok: true; data: T } | { ok: false; errors: Record<string, string> } {
  const result = schema.safeParse(data)
  if (result.success) return { ok: true, data: result.data }
  const errors: Record<string, string> = {}
  for (const issue of result.error.issues) {
    const key = String(issue.path[0] ?? '_')
    if (!errors[key]) errors[key] = issue.message
  }
  return { ok: false, errors }
}
