import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { AuthProvider, RequireAuth, RequireRole } from '@/auth/AuthContext'
import { AppErrorBoundary } from '@/components/feedback/AppErrorBoundary'
import {
  DeviceBlockedPage,
  ForbiddenPage,
  NotFoundPage,
  OfflinePage,
  ServerErrorPage,
  SessionExpiredPage,
} from '@/components/feedback/SaidiErrorScreens'
import { Badge, Card, PageHeader, ToastProvider } from '@/components/ui'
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
import {
  ForgotPasswordPage,
  LoginPage,
  RegisterPage,
  ResetPasswordPage,
  SecuritySettingsPage,
  VerifyOtpPage,
} from '@/pages/auth/AuthPages'
import {
  CatalogPage,
  CourseDetailPage,
  HomePage,
  PathDetailPage,
  TeacherStorefrontPage,
  TeachersDirectoryPage,
} from '@/pages/public/PublicPages'
import { ProfilePage } from '@/pages/shared/ProfilePage'

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 30_000,
      retry: 1,
      refetchOnWindowFocus: false,
    },
  },
})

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
          تم تأسيس المسار والهوية الصعيدية المتجاوبة لصفحة «{identity.title}» وجاهزة للربط التفصيلي في {waveLabel}.
        </p>
      </Card>
    </div>
  )
}

export function AppRoutes() {
  return (
    <Routes>
      {/* 1. Public Storefront — FE-004 («واجهة الدار», «دوار العُمد», «أهل العلم», «سيرة الأستاذ», «بطاقة المقرر», «مشوارك العلمي») */}
      <Route element={<PublicLayout />}>
        <Route index element={<HomePage />} />
        <Route path="courses" element={<CatalogPage />} />
        <Route path="courses/:courseId" element={<CourseDetailPage />} />
        <Route path="teachers" element={<TeachersDirectoryPage />} />
        <Route path="teachers/:slug" element={<TeacherStorefrontPage />} />
        <Route path="paths/:pathId" element={<PathDetailPage />} />

        {/* Custom Saidi Error Routes */}
        <Route path="forbidden" element={<ForbiddenPage />} />
        <Route path="session-expired" element={<SessionExpiredPage />} />
        <Route path="device-blocked" element={<DeviceBlockedPage />} />
        <Route path="offline" element={<OfflinePage />} />
        <Route path="server-error" element={<ServerErrorPage />} />
      </Route>

      {/* 2. Auth Frame 4 Heritage Shell — FE-003 («باب الدار», «الالتحاق بالدار», «توثيق القيد», «استرداد كلمة السر») */}
      <Route element={<AuthLayout />}>
        <Route path="login" element={<LoginPage />} />
        <Route path="register" element={<RegisterPage />} />
        <Route path="register/verify" element={<VerifyOtpPage />} />
        <Route path="forgot-password" element={<ForgotPasswordPage />} />
        <Route path="reset-password" element={<ResetPasswordPage />} />
      </Route>

      {/* 3. Shared Authenticated Account & Notifications («بطاقتك», «ضبط حسابك», «التنبيهات») */}
      <Route element={<RequireAuth />}>
        <Route element={<PublicLayout />}>
          <Route path="profile" element={<div className="mx-auto max-w-5xl px-3.5 sm:px-6 py-4"><ProfilePage /></div>} />
          <Route path="settings/security" element={<div className="mx-auto max-w-5xl px-3.5 sm:px-6 py-4"><SecuritySettingsPage /></div>} />
          <Route path="notifications" element={<div className="mx-auto max-w-5xl px-3.5 sm:px-6 py-4"><WaveScreenPlaceholder identity={SAIDI_DICTIONARY.student.notifications} waveLabel="الموجة ٣" /></div>} />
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

      {/* 9. 404 Catch-All */}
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
