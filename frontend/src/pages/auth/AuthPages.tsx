import React, { useEffect, useState } from 'react'
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { Eye, EyeOff, Laptop, Lock, LogOut, ShieldCheck, Smartphone, Trash2 } from 'lucide-react'
import { accountApi } from '@/api/account-api'
import { ApiClientError, getArabicErrorMessage } from '@/api/http'
import { EGYPTIAN_GOVERNORATES, type GradeLevel } from '@/api/types'
import { roleHomePath, useAuth } from '@/auth/AuthContext'
import {
  Alert,
  Badge,
  Button,
  Card,
  Field,
  Input,
  Modal,
  OtpInput,
  PageHeader,
  Select,
  Textarea,
  inputBaseClass,
  useToast,
} from '@/components/ui'
import { SAIDI_DICTIONARY } from '@/constants/saidi-dictionary'
import { getDeviceLabel } from '@/lib/device'
import { formatDate, formatNumber, normalizeEgyptianPhone, passwordIssues, toLatinDigits } from '@/lib/format'
import {
  changePasswordSchema,
  deleteAccountSchema,
  forgotSchema,
  loginSchema,
  otpSchema,
  registerSchema,
  resetSchema,
  validateSchema,
} from '@/lib/schemas'

const REMEMBER_PHONE_KEY = 'ts.pref.phone'

function PasswordInput({
  label,
  value,
  onChange,
  error,
  placeholder = '••••••••',
  hint,
}: {
  label: string
  value: string
  onChange: (v: string) => void
  error?: string
  placeholder?: string
  hint?: string
}) {
  const [show, setShow] = useState(false)
  return (
    <Field label={label} error={error} hint={hint} required>
      {(id, errId) => (
        <div className="relative">
          <input
            id={id}
            type={show ? 'text' : 'password'}
            value={value}
            onChange={(e) => onChange(e.target.value)}
            placeholder={placeholder}
            aria-invalid={Boolean(error)}
            aria-describedby={errId}
            className={`${inputBaseClass(Boolean(error))} pe-11 ltr-input`}
          />
          <button
            type="button"
            onClick={() => setShow((v) => !v)}
            aria-label={show ? 'إخفاء كلمة المرور' : 'إظهار كلمة المرور'}
            className="absolute end-1.5 top-1/2 -translate-y-1/2 min-h-9 min-w-9 grid place-items-center rounded-lg text-[var(--color-muted)] hover:bg-[var(--color-parchment)]"
          >
            {show ? <EyeOff className="size-4" /> : <Eye className="size-4" />}
          </button>
        </div>
      )}
    </Field>
  )
}

/* ==================== A-01: LOGIN («باب الدار») ==================== */
export function LoginPage() {
  const { login } = useAuth()
  const navigate = useNavigate()
  const loc = useLocation()
  const [params] = useSearchParams()
  const [phone, setPhone] = useState(() => {
    try {
      return localStorage.getItem(REMEMBER_PHONE_KEY) ?? ''
    } catch {
      return ''
    }
  })
  const [password, setPassword] = useState('')
  const [rememberPhone, setRememberPhone] = useState(true)
  const [errors, setErrors] = useState<Record<string, string>>({})
  const [serverErr, setServerErr] = useState<{ code?: string; msg: string } | null>(null)
  const [retrySec, setRetrySec] = useState(0)
  const [loading, setLoading] = useState(false)

  useEffect(() => {
    if (retrySec <= 0) return
    const timer = window.setInterval(() => setRetrySec((s) => Math.max(0, s - 1)), 1000)
    return () => window.clearInterval(timer)
  }, [retrySec])

  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    setServerErr(null)
    const v = validateSchema(loginSchema, { phone, password })
    if (!v.ok) {
      setErrors(v.errors)
      return
    }
    setErrors({})
    setLoading(true)
    try {
      const normalized = normalizeEgyptianPhone(phone)
      try {
        if (rememberPhone) localStorage.setItem(REMEMBER_PHONE_KEY, normalized)
        else localStorage.removeItem(REMEMBER_PHONE_KEY)
      } catch {
        /* ignore storage denial */
      }
      const user = await login(normalized, password)
      const from = (loc.state as { from?: string } | null)?.from
      if (params.get('intent') === 'redeem' && user.role === 'STUDENT') {
        navigate('/student/courses#redeem', { replace: true })
      } else {
        navigate(from || roleHomePath(user.role), { replace: true })
      }
    } catch (err) {
      if (err instanceof ApiClientError) {
        if (err.isRateLimited && err.retryAfterSeconds) setRetrySec(err.retryAfterSeconds)
        setServerErr({ code: err.code, msg: getArabicErrorMessage(err) })
      } else {
        setServerErr({ msg: getArabicErrorMessage(err) })
      }
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="space-y-5">
      <div className="text-center space-y-1">
        <h1 className="font-display text-2xl sm:text-3xl font-extrabold text-[var(--color-navy)]">
          {SAIDI_DICTIONARY.auth.login.title}
        </h1>
        <p className="text-sm text-[var(--color-muted)]">{SAIDI_DICTIONARY.auth.login.subtitle}</p>
      </div>

      {serverErr?.code === 'SEC-008' || serverErr?.code === 'SEC-009' ? (
        <Alert tone="danger" title="حماية الجهاز المسجل الوحيد (D-021)">
          <p>{serverErr.msg}</p>
          <Link to="/device-blocked" className="inline-block mt-2 font-bold underline">
            اعرف خطوات فك ارتباط الجهاز عبر باب العون
          </Link>
        </Alert>
      ) : serverErr ? (
        <Alert tone="danger">{serverErr.msg}</Alert>
      ) : null}

      {retrySec > 0 && (
        <Alert tone="warning" title="تم تفعيل التهدئة المؤقتة (429)">
          يمكنك المحاولة مجددًا بعد <strong>{formatNumber(retrySec)}</strong> ثانية.
        </Alert>
      )}

      <form onSubmit={submit} noValidate className="space-y-4">
        <Input
          label="رقم الموبايل المصري"
          type="tel"
          inputMode="numeric"
          placeholder="01012345678 أو ٠١٠١٢٣٤٥٦٧٨"
          value={phone}
          onChange={(e) => setPhone(e.target.value)}
          error={errors.phone}
          hint="يقبل الأرقام العربية (٠-٩) والإنجليزية لشبكات 010 / 011 / 012 / 015"
          required
        />

        <PasswordInput label="كلمة المرور" value={password} onChange={setPassword} error={errors.password} />

        <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
          <label className="inline-flex items-center gap-2 font-semibold text-[var(--color-charcoal)] cursor-pointer">
            <input
              type="checkbox"
              checked={rememberPhone}
              onChange={(e) => setRememberPhone(e.target.checked)}
              className="rounded"
            />
            تذكّر رقم الموبايل فقط على هذا المتصفح
          </label>
          <Link to="/forgot-password" className="font-bold text-[var(--color-royal)] hover:underline">
            نسيت كلمة المرور؟
          </Link>
        </div>

        <div className="rounded-xl bg-[var(--color-parchment)]/65 px-3.5 py-2.5 text-xs text-[var(--color-charcoal)] flex items-center gap-2">
          <Smartphone className="size-4 shrink-0 text-[var(--color-sage-dark)]" />
          <span>
            سيتم تعريف هذا المتصفح تلقائيًا كجهازك المسجل (<span className="ltr">{getDeviceLabel()}</span>).
          </span>
        </div>

        <Button type="submit" size="lg" loading={loading} disabled={retrySec > 0} className="w-full">
          دخول إلى ساحتك
        </Button>
      </form>

      <p className="text-center text-sm text-[var(--color-charcoal)]">
        معندكش حساب طالب لسه؟{' '}
        <Link to="/register" className="font-extrabold text-[var(--color-royal)] underline">
          {SAIDI_DICTIONARY.auth.register.title} (حساب جديد)
        </Link>
      </p>
    </div>
  )
}

/* ==================== A-02: STUDENT REGISTRATION («الالتحاق بالدار») ==================== */
export function RegisterPage() {
  const navigate = useNavigate()
  const [form, setForm] = useState({
    fullName: '',
    phone: '',
    password: '',
    confirmPassword: '',
    gradeLevel: 'SEC_3' as GradeLevel,
    governorate: 'SOHAG',
    parentPhone: '',
    email: '',
  })
  const [errors, setErrors] = useState<Record<string, string>>({})
  const [serverErr, setServerErr] = useState<string | null>(null)
  const [loading, setLoading] = useState(false)

  const upperGovs = EGYPTIAN_GOVERNORATES.filter((g) => g.isUpperEgypt)
  const otherGovs = EGYPTIAN_GOVERNORATES.filter((g) => !g.isUpperEgypt)
  const pwChecks = passwordIssues(form.password)

  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    setServerErr(null)
    const v = validateSchema(registerSchema, form)
    if (!v.ok) {
      setErrors(v.errors)
      return
    }
    setErrors({})
    setLoading(true)
    try {
      const normalized = normalizeEgyptianPhone(form.phone)
      await accountApi.registerStudent({
        fullName: form.fullName.trim(),
        phone: normalized,
        password: form.password,
        gradeLevel: form.gradeLevel,
        governorate: form.governorate,
        parentPhone: form.parentPhone.trim() || undefined,
        email: form.email.trim() || undefined,
      })
      navigate(`/register/verify?phone=${encodeURIComponent(normalized)}`)
    } catch (err) {
      setServerErr(getArabicErrorMessage(err))
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="space-y-5">
      <div className="text-center space-y-1">
        <h1 className="font-display text-2xl sm:text-3xl font-extrabold text-[var(--color-navy)]">
          {SAIDI_DICTIONARY.auth.register.title}
        </h1>
        <p className="text-sm text-[var(--color-muted)]">{SAIDI_DICTIONARY.auth.register.subtitle}</p>
      </div>

      {serverErr && <Alert tone="danger">{serverErr}</Alert>}

      <form onSubmit={submit} noValidate className="space-y-4">
        <Input
          label="الاسم الثلاثي بالعربية"
          value={form.fullName}
          onChange={(e) => setForm({ ...form, fullName: e.target.value })}
          error={errors.fullName}
          placeholder="مثال: محمود أحمد علي"
          required
        />
        <Input
          label="رقم موبايل الطالب"
          type="tel"
          inputMode="numeric"
          value={form.phone}
          onChange={(e) => setForm({ ...form, phone: e.target.value })}
          error={errors.phone}
          placeholder="01012345678"
          required
        />

        <div className="grid gap-4 sm:grid-cols-2">
          <Select
            label="الصف الدراسي"
            value={form.gradeLevel}
            onChange={(e) => setForm({ ...form, gradeLevel: e.target.value as GradeLevel })}
            error={errors.gradeLevel}
            required
          >
            <option value="SEC_1">الصف الأول الثانوي</option>
            <option value="SEC_2">الصف الثاني الثانوي</option>
            <option value="SEC_3">الصف الثالث الثانوي</option>
          </Select>

          <Select
            label="المحافظة (الصعيد أولًا)"
            value={form.governorate}
            onChange={(e) => setForm({ ...form, governorate: e.target.value })}
            error={errors.governorate}
            required
          >
            <optgroup label="محافظات صعيد مصر">
              {upperGovs.map((g) => (
                <option key={g.code} value={g.code}>
                  {g.label}
                </option>
              ))}
            </optgroup>
            <optgroup label="باقي محافظات الجمهورية">
              {otherGovs.map((g) => (
                <option key={g.code} value={g.code}>
                  {g.label}
                </option>
              ))}
            </optgroup>
          </Select>
        </div>

        <div className="grid gap-4 sm:grid-cols-2">
          <PasswordInput
            label="كلمة المرور"
            value={form.password}
            onChange={(pw) => setForm({ ...form, password: pw })}
            error={errors.password}
          />
          <PasswordInput
            label="تأكيد كلمة المرور"
            value={form.confirmPassword}
            onChange={(pw) => setForm({ ...form, confirmPassword: pw })}
            error={errors.confirmPassword}
          />
        </div>

        <div className="rounded-xl bg-[var(--color-parchment)]/65 px-3.5 py-2 text-xs text-[var(--color-charcoal)]">
          شروط كلمة المرور: ٨ إلى ٧٢ حرفًا (بحد أقصى ٧٢ بايت)، وتضم حرفًا ورقمًا على الأقل.{' '}
          {form.password &&
            (pwChecks.length === 0 ? (
              <span className="font-bold text-[var(--color-success)]">مستوفية للشروط ✓</span>
            ) : (
              <span className="text-[var(--color-warning)]">متبقي: {pwChecks.join('، ')}</span>
            ))}
        </div>

        <div className="grid gap-4 sm:grid-cols-2">
          <Input
            label="موبايل ولي الأمر (اختياري)"
            type="tel"
            inputMode="numeric"
            value={form.parentPhone}
            onChange={(e) => setForm({ ...form, parentPhone: e.target.value })}
            error={errors.parentPhone}
            hint="لازم يختلف عن رقم الطالب"
            placeholder="01112345678"
          />
          <Input
            label="البريد الإلكتروني (اختياري)"
            type="email"
            value={form.email}
            onChange={(e) => setForm({ ...form, email: e.target.value })}
            error={errors.email}
            placeholder="student@example.com"
          />
        </div>

        <p className="text-xs text-[var(--color-muted)] leading-relaxed">
          بتسجيلك، تُحفظ بياناتك التعليمية فقط لتشغيل حسابك وحماية اشتراكاتك وفق قانون حماية البيانات المصري، ولا
          تُشارك مع أي طرف إعلاني.
        </p>

        <Button type="submit" size="lg" loading={loading} className="w-full">
          إرسال رمز التفعيل وإنشاء الحساب
        </Button>
      </form>

      <p className="text-center text-sm">
        عندك حساب بالفعل؟{' '}
        <Link to="/login" className="font-extrabold text-[var(--color-royal)] underline">
          {SAIDI_DICTIONARY.auth.login.title} (تسجيل الدخول)
        </Link>
      </p>
    </div>
  )
}

/* ==================== A-03: PHONE VERIFICATION / OTP («توثيق القيد») ==================== */
export function VerifyOtpPage() {
  const [params] = useSearchParams()
  const navigate = useNavigate()
  const toast = useToast()
  const [phone, setPhone] = useState(params.get('phone') ?? '')
  const [code, setCode] = useState('')
  const [cooldown, setCooldown] = useState(60)
  const [err, setErr] = useState<string | null>(null)
  const [loading, setLoading] = useState(false)

  useEffect(() => {
    if (cooldown <= 0) return
    const timer = window.setInterval(() => setCooldown((s) => Math.max(0, s - 1)), 1000)
    return () => window.clearInterval(timer)
  }, [cooldown])

  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    setErr(null)
    const clean = toLatinDigits(code).replace(/\D/g, '').slice(0, 6)
    const v = validateSchema(otpSchema, { code: clean })
    if (!v.ok) {
      setErr(v.errors.code)
      return
    }
    setLoading(true)
    try {
      await accountApi.verifyRegistrationOtp(phone, clean)
      toast('تم توثيق قيدك وتفعيل حسابك بنجاح! ادخل من باب الدار الآن.', 'success')
      navigate('/login', { replace: true })
    } catch (error) {
      setErr(getArabicErrorMessage(error))
    } finally {
      setLoading(false)
    }
  }

  const resend = async () => {
    setErr(null)
    try {
      const r = await accountApi.resendRegistrationOtp(phone)
      setCooldown(r.resendCooldownSeconds || 60)
      toast('تم إرسال رمز تحقق جديد إلى هاتفك.', 'info')
    } catch (error) {
      setErr(getArabicErrorMessage(error))
    }
  }

  return (
    <div className="space-y-5">
      <div className="text-center space-y-1">
        <h1 className="font-display text-2xl sm:text-3xl font-extrabold text-[var(--color-navy)]">
          {SAIDI_DICTIONARY.auth.verifyOtp.title}
        </h1>
        <p className="text-sm text-[var(--color-muted)]">{SAIDI_DICTIONARY.auth.verifyOtp.subtitle}</p>
      </div>

      <Alert tone="info">
        يُسمح بإعادة إرسال رمز التحقق بحد أقصى ٣ مرات في الساعة لكل رقم، ويُقفل التحقق مؤقتًا بعد ٥ محاولات خاطئة.
      </Alert>

      {err && <Alert tone="danger">{err}</Alert>}

      <form onSubmit={submit} className="space-y-5">
        <Input
          label="رقم الموبايل"
          type="tel"
          inputMode="numeric"
          value={phone}
          onChange={(e) => setPhone(e.target.value)}
          required
        />

        <div className="space-y-2">
          <p className="text-sm font-bold text-[var(--color-navy)] text-center">رمز التحقق (٦ أرقام)</p>
          <OtpInput value={code} onChange={setCode} disabled={loading} />
        </div>

        <Button type="submit" size="lg" loading={loading} className="w-full">
          تأكيد وتفعيل الحساب
        </Button>
      </form>

      <div className="text-center text-sm">
        {cooldown > 0 ? (
          <span className="text-[var(--color-muted)]">
            يمكنك طلب رمز جديد بعد {formatNumber(cooldown)} ثانية
          </span>
        ) : (
          <Button variant="ghost" size="sm" onClick={resend}>
            إعادة إرسال الرمز الآن
          </Button>
        )}
      </div>
    </div>
  )
}

/* ==================== A-04: FORGOT PASSWORD («استرداد كلمة السر») ==================== */
export function ForgotPasswordPage() {
  const navigate = useNavigate()
  const [phone, setPhone] = useState('')
  const [err, setErr] = useState<string | null>(null)
  const [sent, setSent] = useState(false)
  const [cooldown, setCooldown] = useState(0)
  const [loading, setLoading] = useState(false)

  useEffect(() => {
    if (cooldown <= 0) return
    const timer = window.setInterval(() => setCooldown((s) => Math.max(0, s - 1)), 1000)
    return () => window.clearInterval(timer)
  }, [cooldown])

  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    setErr(null)
    const v = validateSchema(forgotSchema, { phone })
    if (!v.ok) {
      setErr(v.errors.phone)
      return
    }
    setLoading(true)
    try {
      const r = await accountApi.forgotPassword(phone)
      setSent(true)
      setCooldown(r?.resendCooldownSeconds || 60)
    } catch (error) {
      setErr(getArabicErrorMessage(error))
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="space-y-5">
      <div className="text-center space-y-1">
        <h1 className="font-display text-2xl sm:text-3xl font-extrabold text-[var(--color-navy)]">
          {SAIDI_DICTIONARY.auth.forgotPassword.title}
        </h1>
        <p className="text-sm text-[var(--color-muted)]">{SAIDI_DICTIONARY.auth.forgotPassword.subtitle}</p>
      </div>

      {err && <Alert tone="danger">{err}</Alert>}
      {sent && (
        <Alert tone="success" title="تم استلام الطلب">
          <p>إذا كان هذا الرقم مسجلًا ونشطًا على المنصة، فقد تم إرسال رمز استرداد سري إليه.</p>
          <p className="text-xs mt-1">لأمان الخصوصية، نعرض نفس الرسالة دون الكشف عن حالة تسجيل الرقم.</p>
          <div className="mt-3">
            <Button
              size="sm"
              onClick={() =>
                navigate(`/reset-password?phone=${encodeURIComponent(normalizeEgyptianPhone(phone))}`)
              }
            >
              الانتقال لإدخال الرمز وكلمة المرور الجديدة
            </Button>
          </div>
        </Alert>
      )}

      <form onSubmit={submit} className="space-y-4">
        <Input
          label="رقم الموبايل المصري"
          type="tel"
          inputMode="numeric"
          value={phone}
          onChange={(e) => setPhone(e.target.value)}
          placeholder="01012345678"
          required
        />
        <Button type="submit" size="lg" loading={loading} disabled={cooldown > 0} className="w-full">
          {cooldown > 0 ? `انتظر ${formatNumber(cooldown)} ثانية لإعادة الطلب` : 'إرسال رمز الاسترداد'}
        </Button>
      </form>

      <p className="text-center text-sm">
        تذكّرت كلمة المرور؟{' '}
        <Link to="/login" className="font-bold text-[var(--color-royal)] underline">
          العودة إلى {SAIDI_DICTIONARY.auth.login.title}
        </Link>
      </p>
    </div>
  )
}

/* ==================== A-05: RESET PASSWORD ==================== */
export function ResetPasswordPage() {
  const [params] = useSearchParams()
  const navigate = useNavigate()
  const toast = useToast()
  const [form, setForm] = useState({
    phone: params.get('phone') ?? '',
    code: '',
    newPassword: '',
    confirmPassword: '',
  })
  const [errors, setErrors] = useState<Record<string, string>>({})
  const [serverErr, setServerErr] = useState<string | null>(null)
  const [loading, setLoading] = useState(false)

  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    setServerErr(null)
    const v = validateSchema(resetSchema, form)
    if (!v.ok) {
      setErrors(v.errors)
      return
    }
    setErrors({})
    setLoading(true)
    try {
      await accountApi.resetPassword(v.data.phone, v.data.code, v.data.newPassword)
      toast('تم تعيين كلمة المرور الجديدة وإبطال جميع الجلسات السابقة.', 'success')
      navigate('/login', { replace: true })
    } catch (error) {
      setServerErr(getArabicErrorMessage(error))
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="space-y-5">
      <div className="text-center space-y-1">
        <h1 className="font-display text-2xl sm:text-3xl font-extrabold text-[var(--color-navy)]">
          تعيين كلمة مرور جديدة
        </h1>
        <p className="text-sm text-[var(--color-muted)]">أدخل رمز التحقق وكلمة المرور الجديدة لحسابك.</p>
      </div>

      <Alert tone="warning" title="تنبيه أمني مهم">
        بمجرد نجاح إعادة تعيين كلمة المرور، سيتم <strong>إنهاء وإبطال جميع جلساتك السابقة تلقائيًا</strong> لحماية
        حسابك.
      </Alert>

      {serverErr && <Alert tone="danger">{serverErr}</Alert>}

      <form onSubmit={submit} noValidate className="space-y-4">
        <Input
          label="رقم الموبايل"
          type="tel"
          inputMode="numeric"
          value={form.phone}
          onChange={(e) => setForm({ ...form, phone: e.target.value })}
          error={errors.phone}
          required
        />

        <div className="space-y-2">
          <p className="text-sm font-bold text-[var(--color-navy)] text-center">رمز التحقق (٦ أرقام)</p>
          <OtpInput
            value={form.code}
            onChange={(code) => setForm({ ...form, code })}
            error={errors.code}
            disabled={loading}
          />
        </div>

        <PasswordInput
          label="كلمة المرور الجديدة"
          value={form.newPassword}
          onChange={(newPassword) => setForm({ ...form, newPassword })}
          error={errors.newPassword}
        />
        <PasswordInput
          label="تأكيد كلمة المرور الجديدة"
          value={form.confirmPassword}
          onChange={(confirmPassword) => setForm({ ...form, confirmPassword })}
          error={errors.confirmPassword}
        />
        <Button type="submit" size="lg" loading={loading} className="w-full">
          حفظ كلمة المرور الجديدة
        </Button>
      </form>
    </div>
  )
}

/* ==================== A-06: SECURITY & ACCOUNT SETTINGS («ضبط حسابك») ==================== */
export function SecuritySettingsPage() {
  const { user, logout } = useAuth()
  const navigate = useNavigate()
  const toast = useToast()
  const devicesQ = useQuery({ queryKey: ['my-devices'], queryFn: accountApi.listOwnDevices })

  const [form, setForm] = useState({ currentPassword: '', newPassword: '', confirmPassword: '' })
  const [errors, setErrors] = useState<Record<string, string>>({})
  const [serverErr, setServerErr] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)

  // D-012 Student self-service account deletion state
  const [deleteOpen, setDeleteOpen] = useState(false)
  const [deletePw, setDeletePw] = useState('')
  const [deleteReason, setDeleteReason] = useState('')
  const [deleteErr, setDeleteErr] = useState<string | null>(null)
  const [deleting, setDeleting] = useState(false)

  const changePw = async (e: React.FormEvent) => {
    e.preventDefault()
    setServerErr(null)
    const v = validateSchema(changePasswordSchema, form)
    if (!v.ok) {
      setErrors(v.errors)
      return
    }
    setErrors({})
    setSaving(true)
    try {
      await accountApi.changePassword(form.currentPassword, form.newPassword)
      setForm({ currentPassword: '', newPassword: '', confirmPassword: '' })
      toast('تم تغيير كلمة المرور وإبطال الجلسات السابقة. سجّل دخولك من جديد.', 'success')
      await logout()
      navigate('/login', { replace: true })
    } catch (err) {
      setServerErr(getArabicErrorMessage(err))
    } finally {
      setSaving(false)
    }
  }

  const confirmDeleteAccount = async (e: React.FormEvent) => {
    e.preventDefault()
    setDeleteErr(null)
    const v = validateSchema(deleteAccountSchema, { currentPassword: deletePw, reason: deleteReason })
    if (!v.ok) {
      setDeleteErr(v.errors.currentPassword ?? v.errors.reason ?? 'تحقق من البيانات المدخلة')
      return
    }
    setDeleting(true)
    try {
      await accountApi.deleteOwnStudentAccount(deletePw, deleteReason)
      setDeleteOpen(false)
      toast('تم حذف حسابك ومحو بياناتك الشخصية بنجاح وفق D-012.', 'info')
      await logout()
      navigate('/', { replace: true })
    } catch (err) {
      setDeleteErr(getArabicErrorMessage(err))
    } finally {
      setDeleting(false)
    }
  }

  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.auth.securitySettings.title}
        subtitle={SAIDI_DICTIONARY.auth.securitySettings.subtitle}
        breadcrumbs={[
          { label: SAIDI_DICTIONARY.auth.profile.title, to: '/profile' },
          { label: SAIDI_DICTIONARY.auth.securitySettings.breadcrumbLabel },
        ]}
        actions={
          <Button
            variant="danger"
            size="sm"
            onClick={async () => {
              await logout()
              navigate('/login')
            }}
          >
            <LogOut className="size-4" /> تسجيل الخروج من الجلسة
          </Button>
        }
      />

      <div className="grid gap-6 md:grid-cols-2">
        {/* Registered Device Status */}
        <Card className="space-y-4">
          <div className="flex items-center gap-2.5">
            <Laptop className="size-5 text-[var(--color-sage-dark)]" />
            <h2 className="text-lg font-extrabold text-[var(--color-navy)]">حالة الجهاز المسجل (D-021)</h2>
          </div>
          <p className="text-sm text-[var(--color-muted)] leading-relaxed">
            لحماية محتوى الأساتذة ومنع مشاركة الحسابات، يُربط حساب الطالب بجهاز واحد نشط. عند تغيير هاتفك يمكنك طلب
            إعادة ضبط الجهاز من <strong>باب العون</strong>.
          </p>
          {devicesQ.data && devicesQ.data.length > 0 ? (
            <div className="space-y-2.5">
              {devicesQ.data.map((d) => (
                <div
                  key={d.id}
                  className="rounded-xl border border-[var(--color-line)] bg-[var(--color-parchment)]/55 p-3.5 space-y-1 text-sm"
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="font-bold ltr truncate">{d.label || 'جهاز مسجل'}</span>
                    <Badge tone={d.status === 'ACTIVE' ? 'success' : 'danger'}>
                      {d.status === 'ACTIVE' ? 'نشط' : 'موقوف'}
                    </Badge>
                  </div>
                  <p className="text-xs text-[var(--color-muted)]">تاريخ الربط: {formatDate(d.firstSeenAt, true)}</p>
                  <p className="text-xs text-[var(--color-muted)]">آخر نشاط: {formatDate(d.lastSeenAt, true)}</p>
                </div>
              ))}
            </div>
          ) : (
            <p className="text-xs text-[var(--color-muted)]">لا توجد أجهزة مسجلة أخرى حاليًا.</p>
          )}
          <div className="rounded-xl bg-[var(--color-info-bg)]/65 p-3 text-xs text-[var(--color-navy)] flex items-start gap-2">
            <ShieldCheck className="size-4 shrink-0 mt-0.5" />
            <span>
              رمز الدخول يُحفظ في ذاكرة الصفحة فقط، ورمز التجديد في كوكي محمية <code className="ltr">HttpOnly</code>{' '}
              لا تُقرأ من المتصفح.
            </span>
          </div>
        </Card>

        {/* Change Password */}
        <Card className="space-y-4">
          <div className="flex items-center gap-2.5">
            <Lock className="size-5 text-[var(--color-royal)]" />
            <h2 className="text-lg font-extrabold text-[var(--color-navy)]">تغيير كلمة المرور</h2>
          </div>
          {serverErr && <Alert tone="danger">{serverErr}</Alert>}
          <form onSubmit={changePw} noValidate className="space-y-3.5">
            <PasswordInput
              label="كلمة المرور الحالية"
              value={form.currentPassword}
              onChange={(v) => setForm({ ...form, currentPassword: v })}
              error={errors.currentPassword}
            />
            <PasswordInput
              label="كلمة المرور الجديدة"
              value={form.newPassword}
              onChange={(v) => setForm({ ...form, newPassword: v })}
              error={errors.newPassword}
            />
            <PasswordInput
              label="تأكيد كلمة المرور الجديدة"
              value={form.confirmPassword}
              onChange={(v) => setForm({ ...form, confirmPassword: v })}
              error={errors.confirmPassword}
            />
            <Button type="submit" loading={saving} className="w-full">
              تحديث كلمة المرور
            </Button>
          </form>
        </Card>
      </div>

      {/* Live D-012 Student Self-Service Account Deletion */}
      {user?.role === 'STUDENT' && (
        <Card tone="parchment" className="border-[var(--color-danger)]/35 space-y-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-lg font-extrabold text-[var(--color-danger)] flex items-center gap-2">
              <Trash2 className="size-5" /> حذف الحساب نهائيًا ومحو البيانات الشخصية (D-012)
            </h2>
            <Badge tone="danger">إجراء نهائي غير قابل للتراجع</Badge>
          </div>
          <p className="text-sm text-[var(--color-charcoal)] leading-relaxed">
            امتثالًا لقانون حماية البيانات الشخصية المصري ١٥١/٢٠٢٠، يمكنك طلب حذف حسابك فورًا. سيتم مسح بياناتك
            الشخصية، أجهزتك المسجلة، تقدم المشاهدة، وإشعاراتك فورًا وتحرير رقم موبايلك، وإنهاء اشتراكاتك النشطة.
          </p>
          <div>
            <Button variant="danger" size="sm" onClick={() => setDeleteOpen(true)}>
              <Trash2 className="size-4" /> طلب حذف حسابي نهائيًا
            </Button>
          </div>
        </Card>
      )}

      <Modal
        open={deleteOpen}
        onClose={() => {
          setDeleteOpen(false)
          setDeleteErr(null)
        }}
        title="تأكيد حذف الحساب نهائيًا"
        footer={
          <>
            <Button variant="outline" size="sm" onClick={() => setDeleteOpen(false)}>
              تراجع
            </Button>
            <Button variant="danger" size="sm" loading={deleting} onClick={confirmDeleteAccount}>
              تأكيد الحذف النهائي
            </Button>
          </>
        }
      >
        <Alert tone="danger" title="تنبيه أخير قبل التنفيذ">
          هذا الإجراء سيمحو ملفك الشخصي وتقدمك وإشعاراتك وأجهزتك فورًا ويُخرجك من المنصة نهائيًا.
        </Alert>
        {deleteErr && <Alert tone="danger">{deleteErr}</Alert>}
        <form onSubmit={confirmDeleteAccount} className="space-y-3.5">
          <PasswordInput
            label="أدخل كلمة المرور الحالية للتأكيد"
            value={deletePw}
            onChange={setDeletePw}
          />
          <Textarea
            label="سبب الحذف (اختياري)"
            value={deleteReason}
            onChange={(e) => setDeleteReason(e.target.value)}
            placeholder="مثال: أنهيت امتحانات الثانوية العامة"
          />
        </form>
      </Modal>
    </div>
  )
}
