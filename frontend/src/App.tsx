import { Suspense, lazy } from 'react'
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
import { SkeletonBlocks, ToastProvider } from '@/components/ui'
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
import { LegalPolicyPage } from '@/pages/public/LegalPolicyPage'
import { ProfilePage } from '@/pages/shared/ProfilePage'
import { NotificationsPage } from '@/pages/shared/NotificationsPage'

// Route-level code splitting so mobile students never download Teacher/Moderator/Admin bundles
const StudentDashboardPage = lazy(() =>
  import('@/pages/student/StudentLearningPages').then((m) => ({ default: m.StudentDashboardPage })),
)
const MyCoursesPage = lazy(() =>
  import('@/pages/student/StudentLearningPages').then((m) => ({ default: m.MyCoursesPage })),
)
const StudentCourseCurriculumPage = lazy(() =>
  import('@/pages/student/StudentLearningPages').then((m) => ({ default: m.StudentCourseCurriculumPage })),
)
const LessonViewerPage = lazy(() =>
  import('@/pages/student/StudentLearningPages').then((m) => ({ default: m.LessonViewerPage })),
)
const ExamRunnerPage = lazy(() =>
  import('@/pages/student/ExamRunnerPage').then((m) => ({ default: m.ExamRunnerPage })),
)
const StudentExamCenterPage = lazy(() =>
  import('@/pages/student/StudentAssessmentsPages').then((m) => ({ default: m.StudentExamCenterPage })),
)
const HomeworkPage = lazy(() =>
  import('@/pages/student/StudentAssessmentsPages').then((m) => ({ default: m.HomeworkPage })),
)
const ResultsListPage = lazy(() =>
  import('@/pages/student/StudentAssessmentsPages').then((m) => ({ default: m.ResultsListPage })),
)
const ResultDetailPage = lazy(() =>
  import('@/pages/student/StudentAssessmentsPages').then((m) => ({ default: m.ResultDetailPage })),
)

const TeacherDashboardPage = lazy(() =>
  import('@/pages/teacher/TeacherContentPages').then((m) => ({ default: m.TeacherDashboardPage })),
)
const TeacherCoursesPage = lazy(() =>
  import('@/pages/teacher/TeacherContentPages').then((m) => ({ default: m.TeacherCoursesPage })),
)
const CourseBuilderPage = lazy(() =>
  import('@/pages/teacher/TeacherContentPages').then((m) => ({ default: m.CourseBuilderPage })),
)
const TeacherPathsPage = lazy(() =>
  import('@/pages/teacher/TeacherContentPages').then((m) => ({ default: m.TeacherPathsPage })),
)
const TeacherVideosPage = lazy(() =>
  import('@/pages/teacher/TeacherContentPages').then((m) => ({ default: m.TeacherVideosPage })),
)
const TeacherReviewsPage = lazy(() =>
  import('@/pages/teacher/TeacherReviewAndExamsPages').then((m) => ({ default: m.TeacherReviewsPage })),
)
const TeacherQuestionsPage = lazy(() =>
  import('@/pages/teacher/TeacherReviewAndExamsPages').then((m) => ({ default: m.TeacherQuestionsPage })),
)
const TeacherExamsPage = lazy(() =>
  import('@/pages/teacher/TeacherReviewAndExamsPages').then((m) => ({ default: m.TeacherExamsPage })),
)
const ManualGradingQueuePage = lazy(() =>
  import('@/pages/teacher/ManualGradingPages').then((m) => ({ default: m.ManualGradingQueuePage })),
)
const ManualGradingDetailPage = lazy(() =>
  import('@/pages/teacher/ManualGradingPages').then((m) => ({ default: m.ManualGradingDetailPage })),
)
const TeacherCodesPage = lazy(() =>
  import('@/pages/teacher/TeacherOpsPages').then((m) => ({ default: m.TeacherCodesPage })),
)
const TeacherStudentsPage = lazy(() =>
  import('@/pages/teacher/TeacherOpsPages').then((m) => ({ default: m.TeacherStudentsPage })),
)
const TeacherStaffPage = lazy(() =>
  import('@/pages/teacher/TeacherOpsPages').then((m) => ({ default: m.TeacherStaffPage })),
)
const TeacherReportsPage = lazy(() =>
  import('@/pages/teacher/TeacherOpsPages').then((m) => ({ default: m.TeacherReportsPage })),
)
const TeacherSettingsPage = lazy(() =>
  import('@/pages/teacher/TeacherOpsPages').then((m) => ({ default: m.TeacherSettingsPage })),
)

const ModeratorDashboardPage = lazy(() =>
  import('@/pages/moderator/ModeratorPages').then((m) => ({ default: m.ModeratorDashboardPage })),
)
const ModeratorContentPage = lazy(() =>
  import('@/pages/moderator/ModeratorPages').then((m) => ({ default: m.ModeratorContentPage })),
)
const ModeratorPathsPage = lazy(() =>
  import('@/pages/moderator/ModeratorPages').then((m) => ({ default: m.ModeratorPathsPage })),
)
const ModeratorVideosPage = lazy(() =>
  import('@/pages/moderator/ModeratorPages').then((m) => ({ default: m.ModeratorVideosPage })),
)
const ModeratorQuestionsPage = lazy(() =>
  import('@/pages/moderator/ModeratorPages').then((m) => ({ default: m.ModeratorQuestionsPage })),
)
const ModeratorExamsPage = lazy(() =>
  import('@/pages/moderator/ModeratorPages').then((m) => ({ default: m.ModeratorExamsPage })),
)
const ModeratorAssessmentsPage = lazy(() =>
  import('@/pages/moderator/ModeratorPages').then((m) => ({ default: m.ModeratorAssessmentsPage })),
)
const ModeratorStudentsPage = lazy(() =>
  import('@/pages/moderator/ModeratorPages').then((m) => ({ default: m.ModeratorStudentsPage })),
)
const ModeratorReportsPage = lazy(() =>
  import('@/pages/moderator/ModeratorPages').then((m) => ({ default: m.ModeratorReportsPage })),
)

const AdminHealthPage = lazy(() =>
  import('@/pages/admin/AdminPages').then((m) => ({ default: m.AdminHealthPage })),
)
const AdminTeachersPage = lazy(() =>
  import('@/pages/admin/AdminPages').then((m) => ({ default: m.AdminTeachersPage })),
)
const AdminSettingsPage = lazy(() =>
  import('@/pages/admin/AdminPages').then((m) => ({ default: m.AdminSettingsPage })),
)
const AdminAuditLogPage = lazy(() =>
  import('@/pages/admin/AdminPages').then((m) => ({ default: m.AdminAuditLogPage })),
)
const AdminSecurityControlsPage = lazy(() =>
  import('@/pages/admin/AdminPages').then((m) => ({ default: m.AdminSecurityControlsPage })),
)
const AdminUsersPage = lazy(() =>
  import('@/pages/admin/AdminCommandCenterPages').then((m) => ({ default: m.AdminUsersPage })),
)
const AdminCoursesPage = lazy(() =>
  import('@/pages/admin/AdminCommandCenterPages').then((m) => ({ default: m.AdminCoursesPage })),
)
const AdminEnrollmentsAndCodesPage = lazy(() =>
  import('@/pages/admin/AdminCommandCenterPages').then((m) => ({ default: m.AdminEnrollmentsAndCodesPage })),
)
const AdminBroadcastsPage = lazy(() =>
  import('@/pages/admin/AdminCommandCenterPages').then((m) => ({ default: m.AdminBroadcastsPage })),
)
const AdminMediaMonitorPage = lazy(() =>
  import('@/pages/admin/AdminCommandCenterPages').then((m) => ({ default: m.AdminMediaMonitorPage })),
)

const SupportStudentsPage = lazy(() =>
  import('@/pages/support/SupportPages').then((m) => ({ default: m.SupportStudentsPage })),
)
const SupportStudentDetailPage = lazy(() =>
  import('@/pages/support/SupportPages').then((m) => ({ default: m.SupportStudentDetailPage })),
)
const SupportDiagnosticsPage = lazy(() =>
  import('@/pages/support/SupportPages').then((m) => ({ default: m.SupportDiagnosticsPage })),
)

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 30_000,
      retry: 1,
      refetchOnWindowFocus: false,
    },
  },
})

export function AppRoutes() {
  return (
    <Suspense fallback={<div className="mx-auto max-w-5xl p-6"><SkeletonBlocks rows={4} /></div>}>
      <Routes>
        {/* 1. Public Storefront — FE-004 */}
        <Route element={<PublicLayout />}>
          <Route index element={<HomePage />} />
          <Route path="courses" element={<CatalogPage />} />
          <Route path="courses/:courseId" element={<CourseDetailPage />} />
          <Route path="teachers" element={<TeachersDirectoryPage />} />
          <Route path="teachers/:slug" element={<TeacherStorefrontPage />} />
          <Route path="paths/:pathId" element={<PathDetailPage />} />
          <Route path="privacy" element={<LegalPolicyPage />} />
          <Route path="terms" element={<LegalPolicyPage />} />

          {/* Custom Saidi Error Routes */}
          <Route path="forbidden" element={<ForbiddenPage />} />
          <Route path="session-expired" element={<SessionExpiredPage />} />
          <Route path="device-blocked" element={<DeviceBlockedPage />} />
          <Route path="offline" element={<OfflinePage />} />
          <Route path="server-error" element={<ServerErrorPage />} />
        </Route>

        {/* 2. Auth Frame 4 Heritage Shell — FE-003 */}
        <Route element={<AuthLayout />}>
          <Route path="login" element={<LoginPage />} />
          <Route path="register" element={<RegisterPage />} />
          <Route path="register/verify" element={<VerifyOtpPage />} />
          <Route path="forgot-password" element={<ForgotPasswordPage />} />
          <Route path="reset-password" element={<ResetPasswordPage />} />
        </Route>

        {/* 3. Shared Authenticated Account & Notifications */}
        <Route element={<RequireAuth />}>
          <Route element={<PublicLayout />}>
            <Route path="profile" element={<div className="mx-auto max-w-5xl px-3.5 sm:px-6 py-4"><ProfilePage /></div>} />
            <Route path="settings/security" element={<div className="mx-auto max-w-5xl px-3.5 sm:px-6 py-4"><SecuritySettingsPage /></div>} />
            <Route path="notifications" element={<div className="mx-auto max-w-5xl px-3.5 sm:px-6 py-4"><NotificationsPage /></div>} />
          </Route>
        </Route>

        {/* 4. Student Portal — Waves 3 & 4 (100% Complete) */}
        <Route path="student" element={<RequireRole allow={['STUDENT']} />}>
          <Route element={<StudentLayout />}>
            <Route index element={<Navigate to="dashboard" replace />} />
            <Route path="dashboard" element={<StudentDashboardPage />} />
            <Route path="courses" element={<MyCoursesPage />} />
            <Route path="courses/:courseId" element={<StudentCourseCurriculumPage />} />
            <Route path="courses/:courseId/lessons/:lessonId" element={<LessonViewerPage />} />
            <Route path="courses/:courseId/homeworks/:homeworkId" element={<HomeworkPage />} />
            <Route path="exams" element={<StudentExamCenterPage />} />
            <Route path="courses/:courseId/exams/:examId/attempt" element={<ExamRunnerPage />} />
            <Route path="results" element={<ResultsListPage />} />
            <Route path="results/:attemptId" element={<ResultDetailPage />} />
          </Route>
        </Route>

        {/* 5. Teacher Portal («ديوان الأستاذ») — Wave 5 (100% Complete) */}
        <Route path="teacher" element={<RequireRole allow={['TEACHER']} />}>
          <Route element={<TeacherLayout />}>
            <Route index element={<Navigate to="dashboard" replace />} />
            <Route path="dashboard" element={<TeacherDashboardPage />} />
            <Route path="courses" element={<TeacherCoursesPage />} />
            <Route path="courses/:courseId/builder" element={<CourseBuilderPage />} />
            <Route path="videos" element={<TeacherVideosPage />} />
            <Route path="paths" element={<TeacherPathsPage />} />
            <Route path="reviews" element={<TeacherReviewsPage />} />
            <Route path="questions" element={<TeacherQuestionsPage />} />
            <Route path="exams" element={<TeacherExamsPage />} />
            <Route path="grading" element={<ManualGradingQueuePage />} />
            <Route path="grading/:attemptId" element={<ManualGradingDetailPage />} />
            <Route path="codes" element={<TeacherCodesPage />} />
            <Route path="students" element={<TeacherStudentsPage />} />
            <Route path="staff" element={<TeacherStaffPage />} />
            <Route path="reports" element={<TeacherReportsPage />} />
            <Route path="settings" element={<TeacherSettingsPage />} />
          </Route>
        </Route>

        {/* 6. Moderator Portal («ديوان المعاون») — Wave 03 Complete 7-Permission Matrix */}
        <Route path="moderator" element={<RequireRole allow={['MODERATOR']} />}>
          <Route element={<ModeratorLayout />}>
            <Route index element={<Navigate to="dashboard" replace />} />
            <Route path="dashboard" element={<ModeratorDashboardPage />} />
            <Route path="content" element={<ModeratorContentPage />} />
            <Route path="content/:courseId/builder" element={<CourseBuilderPage isModeratorMode />} />
            <Route path="paths" element={<ModeratorPathsPage />} />
            <Route path="videos" element={<ModeratorVideosPage />} />
            <Route path="questions" element={<ModeratorQuestionsPage />} />
            <Route path="exams" element={<ModeratorExamsPage />} />
            <Route path="assessments" element={<ModeratorAssessmentsPage />} />
            <Route path="grading" element={<ManualGradingQueuePage />} />
            <Route path="grading/:attemptId" element={<ManualGradingDetailPage />} />
            <Route path="students" element={<ModeratorStudentsPage />} />
            <Route path="reports" element={<ModeratorReportsPage />} />
          </Route>
        </Route>

        {/* 7. Super Admin Command Center («ديوان الإدارة») — Wave 07 (9-Module Complete) */}
        <Route path="admin" element={<RequireRole allow={['SUPER_ADMIN']} />}>
          <Route element={<AdminLayout />}>
            <Route index element={<Navigate to="dashboard" replace />} />
            <Route path="dashboard" element={<AdminHealthPage />} />
            <Route path="users" element={<AdminUsersPage />} />
            <Route path="teachers" element={<AdminTeachersPage />} />
            <Route path="courses" element={<AdminCoursesPage />} />
            <Route path="enrollments" element={<AdminEnrollmentsAndCodesPage />} />
            <Route path="broadcasts" element={<AdminBroadcastsPage />} />
            <Route path="media" element={<AdminMediaMonitorPage />} />
            <Route path="settings" element={<AdminSettingsPage />} />
            <Route path="audit-log" element={<AdminAuditLogPage />} />
            <Route path="security-controls" element={<AdminSecurityControlsPage />} />
          </Route>
        </Route>

        {/* 8. Support Portal («باب العون») — Wave 6 (100% Complete) */}
        <Route path="support" element={<RequireRole allow={['SUPPORT', 'SUPER_ADMIN']} />}>
          <Route element={<SupportLayout />}>
            <Route index element={<Navigate to="students" replace />} />
            <Route path="students" element={<SupportStudentsPage />} />
            <Route path="students/:studentId" element={<SupportStudentDetailPage />} />
            <Route path="diagnostics" element={<SupportDiagnosticsPage />} />
          </Route>
        </Route>

        {/* 9. 404 Catch-All */}
        <Route element={<PublicLayout />}>
          <Route path="*" element={<NotFoundPage />} />
        </Route>
      </Routes>
    </Suspense>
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
