import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Award,
  Bell,
  BookOpen,
  CheckCheck,
  CheckCircle2,
  Home,
  ShieldAlert,
  Sparkles,
} from 'lucide-react'
import { ApiClientError, getArabicErrorMessage } from '@/api/http'
import { notificationsApi, type NotificationItemDto } from '@/api/notifications-api'
import { roleHomePath, useAuth } from '@/auth/AuthContext'
import {
  Badge,
  Button,
  Card,
  EmptyState,
  ErrorState,
  PageHeader,
  Pagination,
  SkeletonBlocks,
  Tabs,
  useToast,
} from '@/components/ui'
import { SAIDI_DICTIONARY } from '@/constants/saidi-dictionary'
import { cn, formatDate, formatNumber } from '@/lib/format'

const PAGE_SIZE = 15

function notificationMeta(type: string): {
  label: string
  tone: 'sage' | 'success' | 'warning' | 'danger' | 'info' | 'neutral'
  Icon: typeof Bell
} {
  const upper = (type || '').toUpperCase()
  if (upper.includes('ENROLL') || upper.includes('COURSE') || upper.includes('CONTENT')) {
    return { label: 'المقررات والحصص', tone: 'sage', Icon: BookOpen }
  }
  if (upper.includes('GRAD') || upper.includes('RESULT') || upper.includes('EXAM')) {
    return { label: 'اللجان والدرجات', tone: 'success', Icon: Award }
  }
  if (upper.includes('SEC') || upper.includes('DEVICE') || upper.includes('AUTH')) {
    return { label: 'أمان الحساب', tone: 'danger', Icon: ShieldAlert }
  }
  if (upper.includes('REVIEW') || upper.includes('APPROV') || upper.includes('REJECT')) {
    return { label: 'مراجعة واعتماد', tone: 'warning', Icon: Sparkles }
  }
  return { label: 'تنبيه عام', tone: 'info', Icon: Bell }
}

function resolveNotificationTarget(item: NotificationItemDto, role?: string): { to: string; label: string } | null {
  const p = item.payload
  if (!p) return null
  const courseId = typeof p.courseId === 'string' ? p.courseId : null
  const lessonId = typeof p.lessonId === 'string' ? p.lessonId : null
  const attemptId = typeof p.attemptId === 'string' ? p.attemptId : null
  const examId = typeof p.examId === 'string' ? p.examId : null

  if (role === 'STUDENT') {
    if (attemptId) {
      const qs = courseId && examId ? `?courseId=${courseId}&examId=${examId}` : ''
      return { to: `/student/results/${attemptId}${qs}`, label: 'عرض النتيجة' }
    }
    if (courseId && lessonId) {
      return { to: `/student/courses/${courseId}/lessons/${lessonId}`, label: 'فتح الحصة' }
    }
    if (courseId) {
      return { to: `/student/courses/${courseId}`, label: 'فتح مجلس المادة' }
    }
  }

  if (role === 'TEACHER' && (item.type || '').toUpperCase().includes('REVIEW')) {
    return { to: '/teacher/reviews', label: 'فتح صندوق الاعتماد' }
  }

  return null
}

/* ==================== NOTIFICATION CENTER («التنبيهات» — REV-005) ==================== */
export function NotificationsPage() {
  const { user } = useAuth()
  const qc = useQueryClient()
  const toast = useToast()
  const [filterTab, setFilterTab] = useState<'all' | 'unread'>('all')
  const [uiPage, setUiPage] = useState(1)

  const unreadCountQ = useQuery({
    queryKey: ['notifications-unread-count'],
    queryFn: notificationsApi.getUnreadCount,
  })

  const listQ = useQuery({
    queryKey: ['notifications', filterTab, uiPage],
    queryFn: () =>
      notificationsApi.list({
        unreadOnly: filterTab === 'unread',
        uiPage,
        size: PAGE_SIZE,
      }),
  })

  const markOneMut = useMutation({
    mutationFn: (id: number) => notificationsApi.markAsRead(id),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ['notifications'] })
      void qc.invalidateQueries({ queryKey: ['notifications-unread-count'] })
      void qc.invalidateQueries({ queryKey: ['student-dashboard'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const markAllMut = useMutation({
    mutationFn: notificationsApi.markAllAsRead,
    onSuccess: (res) => {
      toast(`تم تحديد ${formatNumber(res.markedCount)} تنبيه كمقروء.`, 'success')
      void qc.invalidateQueries({ queryKey: ['notifications'] })
      void qc.invalidateQueries({ queryKey: ['notifications-unread-count'] })
      void qc.invalidateQueries({ queryKey: ['student-dashboard'] })
    },
    onError: (err) => toast(getArabicErrorMessage(err), 'danger'),
  })

  const unreadCount = unreadCountQ.data?.unreadCount ?? 0
  const homePath = roleHomePath(user?.role)

  return (
    <div className="space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.student.notifications.title}
        subtitle={SAIDI_DICTIONARY.student.notifications.subtitle}
        breadcrumbs={[
          { label: 'ساحتك الرئيسية', to: homePath },
          { label: SAIDI_DICTIONARY.student.notifications.breadcrumbLabel },
        ]}
        actions={
          <div className="flex flex-wrap items-center gap-2">
            <Button
              variant="sage"
              size="sm"
              disabled={unreadCount === 0}
              loading={markAllMut.isPending}
              onClick={() => markAllMut.mutate()}
            >
              <CheckCheck className="size-4" /> تحديد الكل كمقروء
            </Button>
            <Link to={homePath}>
              <Button variant="outline" size="sm">
                <Home className="size-4" /> العودة لساحتك
              </Button>
            </Link>
          </div>
        }
      />

      {/* All vs Unread Filter Tabs */}
      <Tabs
        active={filterTab}
        onChange={(next) => {
          setFilterTab(next)
          setUiPage(1)
        }}
        tabs={[
          { key: 'all', label: 'كل التنبيهات' },
          { key: 'unread', label: 'غير المقروءة فقط', badge: unreadCount },
        ]}
      />

      {listQ.isLoading ? (
        <SkeletonBlocks rows={4} />
      ) : listQ.isError || !listQ.data ? (
        <ErrorState
          message={getArabicErrorMessage(listQ.error)}
          correlationId={listQ.error instanceof ApiClientError ? listQ.error.correlationId : undefined}
          onRetry={() => listQ.refetch()}
        />
      ) : listQ.data.items.length === 0 ? (
        <EmptyState
          title={filterTab === 'unread' ? 'لا توجد تنبيهات غير مقروءة حاليًا' : 'صندوق التنبيهات فارغ بعد'}
          description={
            filterTab === 'unread'
              ? 'قرأت كل التنبيهات الواردة لحسابك. يمكنك عرض السجل الكامل من تبويب «كل التنبيهات».'
              : 'ستصلك هنا تنبيهات تفعيل الاشتراكات، نشر النتائج، وتحديثات الأمان أولًا بأول.'
          }
        />
      ) : (
        <div className="space-y-3">
          {listQ.data.items.map((item) => {
            const meta = notificationMeta(item.type)
            const Icon = meta.Icon
            const target = resolveNotificationTarget(item, user?.role)

            return (
              <Card
                key={item.id}
                tone={item.read ? 'surface' : 'parchment'}
                className={cn(
                  'transition-colors',
                  !item.read && 'border-s-4 border-s-[var(--color-sage)]',
                )}
              >
                <div className="flex flex-col sm:flex-row sm:items-start justify-between gap-3">
                  <div className="flex items-start gap-3 min-w-0">
                    <div
                      className={cn(
                        'grid size-10 shrink-0 place-items-center rounded-xl',
                        item.read
                          ? 'bg-[var(--color-parchment)] text-[var(--color-navy)]'
                          : 'bg-[var(--color-navy)] text-[#fffaec]',
                      )}
                    >
                      <Icon className="size-5" aria-hidden />
                    </div>

                    <div className="space-y-1 min-w-0">
                      <div className="flex flex-wrap items-center gap-2">
                        <h2 className="font-extrabold text-sm sm:text-base text-[var(--color-navy)]">
                          {item.title}
                        </h2>
                        <Badge tone={meta.tone}>{meta.label}</Badge>
                        {!item.read && (
                          <span className="inline-flex items-center gap-1 text-xs font-extrabold text-[var(--color-sage-dark)]">
                            <span className="size-2 rounded-full bg-[var(--color-sage)]" /> جديد
                          </span>
                        )}
                      </div>

                      <p className="text-sm text-[var(--color-charcoal)] leading-relaxed break-words">
                        {item.body}
                      </p>

                      <p className="text-xs text-[var(--color-muted)]">
                        {formatDate(item.createdAt, true)}
                      </p>
                    </div>
                  </div>

                  <div className="flex flex-wrap items-center gap-2 ps-13 sm:ps-0 shrink-0">
                    {target && (
                      <Link to={target.to}>
                        <Button size="sm" variant="primary">
                          {target.label}
                        </Button>
                      </Link>
                    )}

                    {!item.read ? (
                      <Button
                        size="sm"
                        variant="outline"
                        loading={markOneMut.isPending && markOneMut.variables === item.id}
                        onClick={() => markOneMut.mutate(item.id)}
                      >
                        <CheckCircle2 className="size-4" /> تحديد كمقروء
                      </Button>
                    ) : (
                      <span className="text-xs font-semibold text-[var(--color-muted)] px-2">مقروء</span>
                    )}
                  </div>
                </div>
              </Card>
            )
          })}

          <Pagination
            page={listQ.data.uiPage}
            pageSize={listQ.data.size}
            total={listQ.data.totalElements}
            onPageChange={(next) => setUiPage(next)}
          />
        </div>
      )}
    </div>
  )
}
