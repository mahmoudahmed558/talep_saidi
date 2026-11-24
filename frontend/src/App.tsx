import { BrowserRouter, Link, Navigate, Route, Routes } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { Sparkles, Ticket } from 'lucide-react'
import { AuthProvider, RequireAuth, RequireRole, useAuth } from '@/auth/AuthContext'
import { AppErrorBoundary } from '@/components/feedback/AppErrorBoundary'
import {
  DeviceBlockedPage,
  ForbiddenPage,
  NotFoundPage,
  OfflinePage,
  ServerErrorPage,
  SessionExpiredPage,
} from '@/components/feedback/SaidiErrorScreens'
import { Badge, Button, Card, PageHeader, ToastProvider } from '@/components/ui'
import { SAIDI_DICTIONARY, type SaidiScreenIdentity } from '@/constants/saidi-dictionary'
import {
  AdminLayout,
  AuthLayout,
  ModeratorLayout,
  PublicLayout,
  StudentLayout,
  SupportLayout,
  TeacherLayout,
} from '@/layouts/Layouts'

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 30_000,
      retry: 1,
      refetchOnWindowFocus: false,
    },
  },
})

/**
 * Reusable wave-ready screen shell used for routes scheduled in Waves 2–6 while Wave 1 establishes
 * the complete router, RBAC guards, layouts, and design system.
 */
function WaveScreenPlaceholder({ identity, waveLabel }: { identity: SaidiScreenIdentity; waveLabel: string }) {
  return (
    <div className="space-y-5">
      <PageHeader
        title={identity.title}
        subtitle={identity.subtitle}
        breadcrumbs={[{ label: SAIDI_DICTIONARY.public.home.title, to: '/' }, { label: identity.breadcrumbLabel }]}
        actions={<Badge tone="sage">{waveLabel}</Badge>}
      />
      <Card tone="parchment" className="space-y-3">
        <p className="text-sm font-bold text-[var(--color-navy)]">
          تم تأسيس المسار والهوية الصعيدية المتجاوبة لصفحة «{identity.title}» بنجاح وجاهزة للربط التفصيلي في {waveLabel}.
        </p>
      </Card>
    </div>
  )
}

/**
 * Authentic 1:1 Figma Hero preview on `واجهة الدار` (`/`) verifying typography, colors, heritage assets,
 * and mobile-first responsiveness right from Wave 1 (expanded with live queries in Wave 2).
 */
function LandingFoundationShell() {
  const { user } = useAuth()

  return (
    <div className="mx-auto max-w-7xl px-3.5 sm:px-6 pt-5 sm:pt-10 space-y-12">
      <section className="relative overflow-hidden rounded-[26px] sm:rounded-[30px] bg-[#3d3d3d] text-[#fffaec] px-5 pt-7 pb-0 sm:px-12 lg:px-16 shadow-[var(--shadow-pop)]">
        <img
          src="/assets/23fef.png"
          alt=""
          width={118}
          height={95}
          className="pointer-events-none hidden md:block absolute left-8 top-28 w-24 opacity-90"
        />
        <img
          src="/assets/55d55.png"
          alt=""
          width={118}
          height={95}
          className="pointer-events-none hidden md:block absolute left-[38%] top-8 w-24 -scale-x-100 opacity-90"
        />

        <div className="grid items-end gap-6 lg:grid-cols-12">
          <div className="lg:col-span-7 py-2 sm:py-10 space-y-5">
            <div className="inline-flex items-center gap-2 rounded-full bg-white/10 px-3.5 py-1.5 text-xs sm:text-sm font-bold text-[#f5ecd5]">
              <Sparkles className="size-4 text-[var(--color-sage)] shrink-0" />
              <span>{SAIDI_DICTIONARY.brand.tagline}</span>
            </div>

            <h1 className="text-3xl sm:text-5xl lg:text-6xl font-normal text-[#fffaec] leading-tight">
              منصة <span className="font-display font-extrabold text-[#f5ecd5]">{SAIDI_DICTIONARY.brand.name}</span>
            </h1>

            <p className="text-base sm:text-2xl font-semibold text-white/95 leading-relaxed max-w-xl">
              دليلك الشامل للتفوق في الثانوية العامة... مع نخبة أهل العلم في الصعيد، شرح مبسط وبندر امتحانات مؤقت ومتابعة أول بأول.
            </p>

            <div className="flex flex-col sm:flex-row flex-wrap items-stretch sm:items-center gap-3 pt-1 pb-4 sm:pb-0">
              <Link to={user ? '/student/dashboard' : '/register'} className="w-full sm:w-auto">
                <Button variant="secondary" size="lg" className="w-full sm:w-auto font-extrabold">
                  {user ? `ادخل ${SAIDI_DICTIONARY.student.dashboard.title}` : SAIDI_DICTIONARY.auth.register.title}
                </Button>
              </Link>
              {!user && (
                <Link to="/login" className="w-full sm:w-auto">
                  <Button
                    variant="outline"
                    size="lg"
                    className="w-full sm:w-auto bg-transparent text-[#fffaec] border-[#f5ecd5]/50 hover:bg-white/10"
                  >
                    {SAIDI_DICTIONARY.auth.login.title}
                  </Button>
                </Link>
              )}
              <Link
                to={user?.role === 'STUDENT' ? '/student/courses#redeem' : '/login?intent=redeem'}
                className="w-full sm:w-auto"
              >
                <Button variant="sage" size="lg" className="w-full sm:w-auto">
                  <Ticket className="size-5" /> فعّل كود المقرر
                </Button>
              </Link>
            </div>
          </div>

          <div className="lg:col-span-5 flex justify-center lg:justify-end">
            <img
              src="/assets/b26de.png"
              alt="طالب صعيدي متفوق"
              width={420}
              height={460}
              className="w-56 sm:w-80 lg:w-96 h-auto object-contain select-none"
            />
          </div>
        </div>
      </section>
    </div>
  )
}

export function AppRoutes() {
  return (
    <Routes>
      {/* 1. Public Storefront («واجهة الدار», «دوار العُمد», «أهل العلم») */}
      <Route element={<PublicLayout />}>
        <Route index element={<LandingFoundationShell />} />
        <Route path="courses" element={<div className="mx-auto max-w-7xl p-4 sm:p-6"><WaveScreenPlaceholder identity={SAIDI_DICTIONARY.public.catalog} waveLabel="الموجة ٢" /></div>} />
        <Route path="courses/:courseId" element={<div className="mx-auto max-w-7xl p-4 sm:p-6"><WaveScreenPlaceholder identity={SAIDI_DICTIONARY.public.courseDetail} waveLabel="الموجة ٢" /></div>} />
        <Route path="teachers" element={<div className="mx-auto max-w-7xl p-4 sm:p-6"><WaveScreenPlaceholder identity={SAIDI_DICTIONARY.public.teachersDirectory} waveLabel="الموجة ٢" /></div>} />
        <Route path="teachers/:slug" element={<div className="mx-auto max-w-7xl p-4 sm:p-6"><WaveScreenPlaceholder identity={SAIDI_DICTIONARY.public.teacherProfile} waveLabel="الموجة ٢" /></div>} />
        <Route path="paths/:pathId" element={<div className="mx-auto max-w-7xl p-4 sm:p-6"><WaveScreenPlaceholder identity={SAIDI_DICTIONARY.public.learningPath} waveLabel="الموجة ٢" /></div>} />

        {/* Custom Saidi Error Routes inside Public Shell */}
        <Route path="forbidden" element={<ForbiddenPage />} />
        <Route path="session-expired" element={<SessionExpiredPage />} />
        <Route path="device-blocked" element={<DeviceBlockedPage />} />
        <Route path="offline" element={<OfflinePage />} />
        <Route path="server-error" element={<ServerErrorPage />} />
      </Route>

      {/* 2. Auth Frame 4 Heritage Shell («باب الدار», «الالتحاق بالدار», «توثيق القيد») */}
      <Route element={<AuthLayout />}>
        <Route path="login" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.auth.login} waveLabel="الموجة ٢" />} />
        <Route path="register" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.auth.register} waveLabel="الموجة ٢" />} />
        <Route path="register/verify" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.auth.verifyOtp} waveLabel="الموجة ٢" />} />
        <Route path="forgot-password" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.auth.forgotPassword} waveLabel="الموجة ٢" />} />
        <Route path="reset-password" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.auth.forgotPassword} waveLabel="الموجة ٢" />} />
      </Route>

      {/* 3. Shared Authenticated Account & Notifications («بطاقتك», «ضبط حسابك», «التنبيهات») */}
      <Route element={<RequireAuth />}>
        <Route element={<PublicLayout />}>
          <Route path="profile" element={<div className="mx-auto max-w-5xl p-4 sm:p-6"><WaveScreenPlaceholder identity={SAIDI_DICTIONARY.auth.profile} waveLabel="الموجة ٢" /></div>} />
          <Route path="settings/security" element={<div className="mx-auto max-w-5xl p-4 sm:p-6"><WaveScreenPlaceholder identity={SAIDI_DICTIONARY.auth.securitySettings} waveLabel="الموجة ٢" /></div>} />
          <Route path="notifications" element={<div className="mx-auto max-w-5xl p-4 sm:p-6"><WaveScreenPlaceholder identity={SAIDI_DICTIONARY.student.notifications} waveLabel="الموجة ٣" /></div>} />
        </Route>
      </Route>

      {/* 4. Student Portal («ساحة الدار», «حصصي», «بندر الامتحانات», «كشف الدرجات») */}
      <Route path="student" element={<RequireRole allow={['STUDENT']} />}>
        <Route element={<StudentLayout />}>
          <Route index element={<Navigate to="dashboard" replace />} />
          <Route path="dashboard" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.student.dashboard} waveLabel="الموجة ٣" />} />
          <Route path="courses" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.student.myCourses} waveLabel="الموجة ٣" />} />
          <Route path="courses/:courseId" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.student.courseSyllabus} waveLabel="الموجة ٣" />} />
          <Route path="courses/:courseId/lessons/:lessonId" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.student.lessonPlayer} waveLabel="الموجة ٣" />} />
          <Route path="courses/:courseId/homeworks/:homeworkId" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.student.homeworkView} waveLabel="الموجة ٤" />} />
          <Route path="exams" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.student.examCenter} waveLabel="الموجة ٤" />} />
          <Route path="courses/:courseId/exams/:examId/attempt" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.student.examRunner} waveLabel="الموجة ٤" />} />
          <Route path="results" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.student.results} waveLabel="الموجة ٤" />} />
          <Route path="results/:attemptId" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.student.results} waveLabel="الموجة ٤" />} />
        </Route>
      </Route>

      {/* 5. Teacher Portal («ديوان الأستاذ») */}
      <Route path="teacher" element={<RequireRole allow={['TEACHER']} />}>
        <Route element={<TeacherLayout />}>
          <Route index element={<Navigate to="dashboard" replace />} />
          <Route path="dashboard" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.teacher.dashboard} waveLabel="الموجة ٥" />} />
          <Route path="courses" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.teacher.courses} waveLabel="الموجة ٥" />} />
          <Route path="courses/:courseId/builder" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.teacher.curriculumBuilder} waveLabel="الموجة ٥" />} />
          <Route path="paths" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.teacher.paths} waveLabel="الموجة ٥" />} />
          <Route path="reviews" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.teacher.reviewInbox} waveLabel="الموجة ٥" />} />
          <Route path="questions" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.teacher.questionBank} waveLabel="الموجة ٥" />} />
          <Route path="exams" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.teacher.exams} waveLabel="الموجة ٥" />} />
          <Route path="grading" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.teacher.grading} waveLabel="الموجة ٤" />} />
          <Route path="codes" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.teacher.activationCodes} waveLabel="الموجة ٥" />} />
          <Route path="students" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.teacher.students} waveLabel="الموجة ٥" />} />
          <Route path="staff" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.teacher.staff} waveLabel="الموجة ٥" />} />
          <Route path="reports" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.teacher.reports} waveLabel="الموجة ٥" />} />
          <Route path="settings" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.teacher.settings} waveLabel="الموجة ٥" />} />
        </Route>
      </Route>

      {/* 6. Moderator Portal («ديوان المعاون») */}
      <Route path="moderator" element={<RequireRole allow={['MODERATOR']} />}>
        <Route element={<ModeratorLayout />}>
          <Route index element={<Navigate to="dashboard" replace />} />
          <Route path="dashboard" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.moderator.dashboard} waveLabel="الموجة ٥" />} />
          <Route path="content" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.moderator.contentDrafts} waveLabel="الموجة ٥" />} />
          <Route path="assessments" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.moderator.assessmentDrafts} waveLabel="الموجة ٥" />} />
          <Route path="grading" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.moderator.essayGrading} waveLabel="الموجة ٤" />} />
        </Route>
      </Route>

      {/* 7. Super Admin Portal («ديوان الإدارة») */}
      <Route path="admin" element={<RequireRole allow={['SUPER_ADMIN']} />}>
        <Route element={<AdminLayout />}>
          <Route index element={<Navigate to="dashboard" replace />} />
          <Route path="dashboard" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.admin.dashboard} waveLabel="الموجة ٦" />} />
          <Route path="teachers" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.admin.teachers} waveLabel="الموجة ٦" />} />
          <Route path="settings" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.admin.settings} waveLabel="الموجة ٦" />} />
          <Route path="audit-log" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.admin.auditLog} waveLabel="الموجة ٦" />} />
          <Route path="security-controls" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.admin.securityControls} waveLabel="الموجة ٦" />} />
        </Route>
      </Route>

      {/* 8. Support Portal («باب العون») */}
      <Route path="support" element={<RequireRole allow={['SUPPORT', 'SUPER_ADMIN']} />}>
        <Route element={<SupportLayout />}>
          <Route index element={<Navigate to="students" replace />} />
          <Route path="students" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.support.students} waveLabel="الموجة ٦" />} />
          <Route path="diagnostics" element={<WaveScreenPlaceholder identity={SAIDI_DICTIONARY.support.diagnostics} waveLabel="الموجة ٦" />} />
        </Route>
      </Route>

      {/* 9. 404 Catch-All inside Public Layout */}
      <Route element={<PublicLayout />}>
        <Route path="*" element={<NotFoundPage />} />
      </Route>
    </Routes>
  )
}

export default function App() {
  return (
    <AppErrorBoundary>
      <QueryClientProvider client={queryClient}>
        <ToastProvider>
          <BrowserRouter>
            <AuthProvider>
              <AppRoutes />
            </AuthProvider>
          </BrowserRouter>
        </ToastProvider>
      </QueryClientProvider>
    </AppErrorBoundary>
  )
}
