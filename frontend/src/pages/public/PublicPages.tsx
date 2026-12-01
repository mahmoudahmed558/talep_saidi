import { useState } from 'react'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { BookOpen, Eye, Filter, Lock, PlayCircle, Search, Sparkles, Ticket } from 'lucide-react'
import { FreePreviewHlsVideo } from '@/components/media/ProtectedHlsPlayer'
import { getArabicErrorMessage } from '@/api/http'
import {
  publicApi,
  type LessonPlaybackDto,
  type PublicCourseSummaryDto,
  type PublicTeacherDirectoryItemDto,
} from '@/api/public-api'
import { GRADE_LABELS, type GradeLevel } from '@/api/types'
import { useAuth } from '@/auth/AuthContext'
import {
  Alert,
  Badge,
  Button,
  Card,
  EmptyState,
  ErrorState,
  Modal,
  PageHeader,
  Pagination,
  SkeletonBlocks,
} from '@/components/ui'
import { SAIDI_DICTIONARY } from '@/constants/saidi-dictionary'
import { formatDuration, formatEGP, formatNumber, minorToEgp } from '@/lib/format'
import { resolveMediaUrl } from '@/lib/media'

const DEFAULT_SUBJECTS = [
  'الفيزياء',
  'الكيمياء',
  'الأحياء',
  'الرياضيات',
  'اللغة العربية',
  'اللغة الإنجليزية',
  'اللغة الفرنسية',
  'التاريخ',
  'الجغرافيا',
  'الفلسفة والمنطق',
  'علم النفس والاجتماع',
]

export function CourseCard({ c }: { c: PublicCourseSummaryDto }) {
  const priceText = c.priceFormatted || formatEGP(minorToEgp(c.priceMinor))
  const coverUrl = resolveMediaUrl(c.coverKey, '/assets/eaddf.png') ?? '/assets/eaddf.png'
  return (
    <article className="group rounded-[var(--radius-lg)] border border-[var(--color-line)] bg-white overflow-hidden shadow-[var(--shadow-card)] flex flex-col justify-between transition-transform hover:-translate-y-0.5">
      <div>
        <div className="relative h-40 bg-[var(--color-parchment)] flex items-center justify-center p-4 overflow-hidden">
          <img
            src={coverUrl}
            alt=""
            onError={(e) => {
              if (!e.currentTarget.src.endsWith('/assets/eaddf.png')) {
                e.currentTarget.src = '/assets/eaddf.png'
              }
            }}
            className="max-h-32 w-auto object-contain transition-transform group-hover:scale-105"
          />
          <Badge tone="sage" className="absolute top-3 start-3">
            {GRADE_LABELS[c.gradeLevel]}
          </Badge>
          <Badge tone="neutral" className="absolute top-3 end-3">
            {c.subject}
          </Badge>
        </div>
        <div className="p-4 sm:p-5 space-y-2">
          <h3 className="text-base sm:text-lg font-extrabold text-[var(--color-navy)] line-clamp-2">{c.title}</h3>
          <Link
            to={`/teachers/${c.teacherSlug}`}
            className="inline-block text-xs font-bold text-[var(--color-royal)] hover:underline"
          >
            {c.teacherName}
          </Link>
          {c.description && <p className="text-sm text-[var(--color-muted)] line-clamp-2">{c.description}</p>}
        </div>
      </div>
      <div className="border-t border-[var(--color-line)]/70 bg-[var(--color-surface-warm)] px-4 sm:px-5 py-3.5 flex items-center justify-between gap-2">
        <span className="text-base font-extrabold text-[var(--color-navy)]">{priceText}</span>
        <Link to={`/courses/${c.id}`}>
          <Button variant="primary" size="sm">
            {SAIDI_DICTIONARY.public.courseDetail.title}
          </Button>
        </Link>
      </div>
    </article>
  )
}

function TeacherShowcaseCard({ t }: { t: PublicTeacherDirectoryItemDto }) {
  const avatarUrl = resolveMediaUrl(t.avatarKey, '/assets/7048c.png') ?? '/assets/7048c.png'
  return (
    <div className="rounded-[30px] sm:rounded-[34px] overflow-hidden bg-[#112a46] text-[#f5ecd5] shadow-[var(--shadow-card)] flex flex-col">
      <div className="bg-[#578e7e] pt-6 px-6 flex justify-center">
        <img
          src={avatarUrl}
          alt={t.displayName}
          width={220}
          height={220}
          onError={(e) => {
            if (!e.currentTarget.src.endsWith('/assets/7048c.png')) {
              e.currentTarget.src = '/assets/7048c.png'
            }
          }}
          className="size-40 sm:size-48 object-contain rounded-2xl"
        />
      </div>
      <div className="p-5 sm:p-6 text-center space-y-2 flex-1 flex flex-col justify-between">
        <div className="space-y-1.5">
          <h3 className="text-xl sm:text-2xl font-black text-[#f5ecd5]">{t.displayName}</h3>
          <p className="text-base sm:text-lg font-semibold text-[#f5ecd5]/90">{t.subject}</p>
          <p className="text-xs sm:text-sm text-[#f5ecd5]/80">
            {formatNumber(t.publishedCoursesCount)} مقررات منشورة
          </p>
          {t.bio && <p className="text-xs text-[#f5ecd5]/75 line-clamp-2 pt-1">{t.bio}</p>}
        </div>
        <div className="pt-3">
          <Link to={`/teachers/${t.slug}`} className="inline-block w-full sm:w-auto">
            <span className="inline-flex min-h-11 w-full sm:w-auto items-center justify-center rounded-[13.5px] bg-[#fffaec] px-7 text-base font-bold text-[#112a46] hover:bg-[#f5ecd5] transition-colors">
              عرض {SAIDI_DICTIONARY.public.teacherProfile.title}
            </span>
          </Link>
        </div>
      </div>
    </div>
  )
}

function PreviewHlsPlayer({ playback }: { playback: LessonPlaybackDto }) {
  return (
    <div className="space-y-3">
      <div className="overflow-hidden rounded-2xl bg-black aspect-video">
        <FreePreviewHlsVideo hlsUrl={playback.hlsUrl} />
      </div>
      <p className="text-xs text-[var(--color-muted)] text-center">
        معاينة مجانية مؤقتة بإذن الأستاذ — باقي دروس المقرر تتطلب اشتراكًا مفعلًا وروابط بث موقّعة.
      </p>
    </div>
  )
}

/* ==================== P-01: HOMEPAGE («واجهة الدار» — 1:1 Figma Heritage) ==================== */
export function HomePage() {
  const { user } = useAuth()
  const navigate = useNavigate()
  const [heroSearch, setHeroSearch] = useState('')

  const featuredCoursesQ = useQuery({
    queryKey: ['public-home-courses'],
    queryFn: () => publicApi.searchCourses({ uiPage: 1, size: 4 }),
  })
  const featuredTeachersQ = useQuery({
    queryKey: ['public-home-teachers'],
    queryFn: () => publicApi.listTeachers({ uiPage: 1, size: 3 }),
  })

  const whyCards = [
    {
      title: 'مدرسون متميزون',
      body: 'تعلم على يد نخبة من أقوى المدرسين في الصعيد، بخبرة سنوات في المناهج المصرية.',
      icon: '/assets/afb6d.png',
    },
    {
      title: 'شرح مبسط ومباشر',
      body: 'شروحات فيديو واضحة ومبسطة لأصعب الدروس، بأسلوب تفاعلي يضمن فهمك الكامل.',
      icon: '/assets/fb81e.png',
    },
    {
      title: 'متابعة ودعم مستمر',
      body: 'فريق باب العون متخصص للإجابة على كل استفساراتك ومساعدتك في رحلتك التعليمية.',
      icon: '/assets/bb86e.png',
    },
    {
      title: 'مراجعات شاملة وبندر امتحانات',
      body: 'جهز نفسك للاختبارات بمراجعات نهائية مكثفة، وامتحانات دورية لتقييم مستواك أول بأول.',
      icon: '/assets/4cf66.png',
    },
    {
      title: 'مرونة في التعلم',
      body: 'ادرس في أي وقت ومن أي مكان يناسبك، وبالسرعة اللي تفضلها حتى من تليفونك.',
      icon: '/assets/60356.png',
    },
    {
      title: 'جودة تعليمية بأسعار مناسبة',
      body: 'نقدم لك أفضل جودة تعليمية بأقل التكاليف لطلاب الثانوية في كل محافظات الصعيد.',
      icon: '/assets/435a4.png',
    },
  ]

  const stageCards: { grade: GradeLevel; title: string; tagline: string; img: string; flip?: boolean }[] = [
    { grade: 'SEC_1', title: 'الصف الأول الثانوي', tagline: 'اتأسس صح!', img: '/assets/c89fb.png' },
    { grade: 'SEC_2', title: 'الصف الثاني الثانوي', tagline: 'افهم صح!', img: '/assets/eaddf.png' },
    { grade: 'SEC_3', title: 'الصف الثالث الثانوي', tagline: 'طبق صح!', img: '/assets/3b04f.png', flip: true },
  ]

  const coreValues = [
    { title: 'سهولة الوصول', sub: 'توفير تعليم عالي الجودة لجميع طلاب الصعيد، بغض النظر عن موقعهم الجغرافي.' },
    { title: 'تميز المدرسين', sub: 'اختيار نخبة من أفضل معلمي الثانوية العامة أصحاب الخبرة الحقيقية.' },
    { title: 'التطور المستمر', sub: 'أدوات تقييم وامتحانات مؤقتة تحاكي تجربة الاختبار الفعلي بدقة.' },
    { title: 'بناء جيل واعد', sub: 'تمكين الطالب من الفهم العميق والتفكير النقدي بدل الحفظ المؤقت.' },
    { title: 'مجتمع داعم', sub: 'بيئة تعليمية تحترم هوية الصعيد وتدعم الطالب من أول درس ليوم الامتحان.' },
    { title: 'الابتكار والإبداع', sub: 'شروحات بصرية وملازم منظمة وتجربة سلسة حتى مع الإنترنت الضعيف.' },
  ]

  return (
    <div className="space-y-16 sm:space-y-20 pb-8">
      {/* 1. HERO SECTION (1:1 Figma Frame 3 `elsaidy` charcoal card, student portrait & doves) */}
      <section className="mx-auto max-w-7xl px-3.5 sm:px-6 pt-5 sm:pt-10">
        <div className="relative overflow-hidden rounded-[26px] sm:rounded-[30px] bg-[#3d3d3d] text-[#fffaec] px-5 pt-7 pb-0 sm:px-12 lg:px-16 shadow-[var(--shadow-pop)]">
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

          <div className="grid items-end gap-6 sm:gap-8 lg:grid-cols-12">
            <div className="lg:col-span-7 py-2 sm:py-10 space-y-5 sm:space-y-6">
              <div className="inline-flex items-center gap-2 rounded-full bg-white/10 px-3.5 py-1.5 text-xs sm:text-sm font-bold text-[#f5ecd5]">
                <Sparkles className="size-4 text-[var(--color-sage)] shrink-0" />
                <span>{SAIDI_DICTIONARY.brand.tagline}</span>
              </div>

              <h1 className="text-3xl sm:text-5xl lg:text-6xl font-normal text-[#fffaec] leading-tight">
                منصة <span className="font-display font-extrabold text-[#f5ecd5]">{SAIDI_DICTIONARY.brand.name}</span>
              </h1>

              <p className="text-base sm:text-2xl font-semibold text-white/95 leading-relaxed max-w-xl">
                دليلك الشامل للتفوق... مع أقوى المدرسين في الصعيد، شرح منظم وبندر امتحانات مؤقت ومتابعة أول بأول.
              </p>

              <form
                onSubmit={(e) => {
                  e.preventDefault()
                  navigate(`/courses${heroSearch.trim() ? `?q=${encodeURIComponent(heroSearch.trim())}` : ''}`)
                }}
                className="flex flex-col sm:flex-row gap-2.5 max-w-xl"
                role="search"
              >
                <div className="relative flex-1">
                  <Search className="size-4 text-[var(--color-charcoal)]/70 absolute start-4 top-1/2 -translate-y-1/2 pointer-events-none" />
                  <input
                    type="search"
                    value={heroSearch}
                    onChange={(e) => setHeroSearch(e.target.value)}
                    placeholder={SAIDI_DICTIONARY.public.searchPlaceholder}
                    aria-label="دوّر على العلم"
                    className="h-12 w-full rounded-[18px] bg-[#fffaec] ps-11 pe-4 text-sm text-[var(--color-navy)] placeholder:text-[var(--color-muted)]"
                  />
                </div>
                <Button type="submit" variant="sage" size="md" className="h-12 rounded-[18px] w-full sm:w-auto">
                  تصفح {SAIDI_DICTIONARY.public.catalog.title}
                </Button>
              </form>

              <div className="flex flex-col sm:flex-row flex-wrap items-stretch sm:items-center gap-3 pt-1">
                <Link to={user ? '/student/dashboard' : '/register'} className="w-full sm:w-auto">
                  <span className="inline-flex h-13 w-full sm:w-auto items-center justify-center rounded-[22px] bg-[#f5ecd5] px-8 text-lg sm:text-xl font-bold text-[#112a46] hover:bg-white transition-colors">
                    {user ? `ادخل ${SAIDI_DICTIONARY.student.dashboard.title}` : SAIDI_DICTIONARY.auth.register.title}
                  </span>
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
                src="/assets/631b3.png"
                alt="طالب صعيدي"
                width={440}
                height={660}
                className="max-h-[300px] sm:max-h-[450px] w-auto object-contain select-none"
              />
            </div>
          </div>
        </div>
      </section>

      {/* 2. WHY TALEB SAIDI (1:1 Figma `why` section) */}
      <section className="mx-auto max-w-7xl px-3.5 sm:px-6">
        <div className="text-center space-y-3">
          <img src="/assets/60149.png" alt="هوية طالب صعيدي" width={320} height={188} className="mx-auto h-32 sm:h-44 w-auto object-contain" />
          <h2 className="font-display text-2xl sm:text-4xl font-bold text-[#3d3d3d]">ليه تختار منصة طالب صعيدي؟</h2>
          <img src="/assets/e99b1.png" alt="" width={619} height={140} className="mx-auto h-14 sm:h-24 w-full max-w-3xl object-contain" />
        </div>

        <div className="mt-4 rounded-[30px] sm:rounded-[42px] bg-[#f5ecd5] border border-[var(--color-line)] p-4 sm:p-10 lg:p-12">
          <div className="grid gap-4 sm:gap-6 sm:grid-cols-2 lg:grid-cols-3">
            {whyCards.map((c) => (
              <div
                key={c.title}
                className="rounded-[22px] sm:rounded-[25px] bg-[#3d3d3d] text-[#f5ecd5] p-5 sm:p-6 flex flex-col items-center text-center gap-3 shadow-md"
              >
                <img src={c.icon} alt="" width={56} height={56} className="size-14 object-contain" />
                <h3 className="text-lg sm:text-2xl font-semibold text-[#f5ecd5]">{c.title}</h3>
                <p className="text-sm text-[#f5ecd5]/90 leading-relaxed">{c.body}</p>
              </div>
            ))}
          </div>
        </div>
      </section>

      {/* 3. CHOOSE YOUR GRADE (1:1 Figma `stage` section + mustache) */}
      <section className="space-y-6">
        <div className="mx-auto max-w-7xl px-3.5 sm:px-6 text-center space-y-2">
          <h2 className="font-display text-2xl sm:text-4xl font-bold text-[#3d3d3d]">اختر مرحلتك التعليمية</h2>
          <div className="flex items-center justify-center gap-2 sm:gap-3">
            <img src="/assets/86d48.png" alt="" width={36} height={78} className="h-12 sm:h-14 w-auto object-contain" />
            <img src="/assets/a8342.png" alt="" width={380} height={37} className="h-7 sm:h-9 w-48 sm:w-96 rounded-full object-cover" />
            <img src="/assets/86d48.png" alt="" width={36} height={78} className="h-12 sm:h-14 w-auto object-contain" />
          </div>
        </div>

        <div className="relative bg-[#3d3d3d]/95 py-10 sm:py-16 overflow-hidden">
          <img src="/assets/09b55.png" alt="" width={106} height={142} className="pointer-events-none absolute start-6 sm:start-10 top-8 w-20 sm:w-28 opacity-20 rounded-full" />
          <img src="/assets/09b55.png" alt="" width={106} height={142} className="pointer-events-none absolute end-6 sm:end-10 bottom-8 w-20 sm:w-28 opacity-20 rounded-full" />

          <div className="relative mx-auto max-w-7xl px-3.5 sm:px-6">
            <div className="grid gap-6 md:grid-cols-3">
              {stageCards.map((st) => (
                <div
                  key={st.grade}
                  className="rounded-[20px] bg-[#f5ecd5] p-6 text-center flex flex-col items-center justify-between gap-4 shadow-[8px_10px_0px_rgba(12,11,11,0.45)]"
                >
                  <img
                    src={st.img}
                    alt={st.title}
                    width={298}
                    height={164}
                    className={`h-32 sm:h-36 w-auto object-contain ${st.flip ? '-scale-x-100' : ''}`}
                  />
                  <div className="space-y-1">
                    <h3 className="text-xl sm:text-3xl font-bold text-[#3d3d3d]">{st.title}</h3>
                    <p className="text-base sm:text-lg text-[#3d3d3d]/85">{st.tagline}</p>
                  </div>
                  <Link to={`/courses?grade=${st.grade}`} className="w-full sm:w-auto">
                    <span className="inline-flex h-12 w-full sm:w-auto items-center justify-center rounded-[15.5px] bg-[#578e7e] px-7 text-lg font-bold text-[#f5ecd5] hover:bg-[#3f6f61] transition-colors">
                      تصفح {SAIDI_DICTIONARY.public.catalog.title}
                    </span>
                  </Link>
                </div>
              ))}
            </div>

            <div className="mt-10 text-center space-y-2">
              <p className="text-xl sm:text-3xl font-bold text-[#f5ecd5]">يعني ماعتختارش الصف!!</p>
              <img src="/assets/546ff.png" alt="" width={160} height={46} className="mx-auto h-9 sm:h-10 w-auto object-contain" />
            </div>
          </div>
        </div>
      </section>

      {/* 4. FEATURED PUBLISHED COURSES («دوار العُمد») */}
      <section className="mx-auto max-w-7xl px-3.5 sm:px-6 space-y-6">
        <div className="flex flex-wrap items-end justify-between gap-3">
          <div>
            <Badge tone="sage">{SAIDI_DICTIONARY.public.catalog.title}</Badge>
            <h2 className="mt-1 font-display text-2xl sm:text-4xl font-bold text-[#3d3d3d]">أحدث المقررات المنشورة</h2>
            <p className="text-sm text-[var(--color-muted)]">{SAIDI_DICTIONARY.public.catalog.subtitle}</p>
          </div>
          <Link to="/courses">
            <Button variant="outline">عرض كل {SAIDI_DICTIONARY.public.catalog.title}</Button>
          </Link>
        </div>

        {featuredCoursesQ.isLoading ? (
          <SkeletonBlocks rows={2} />
        ) : (featuredCoursesQ.data?.items.length ?? 0) === 0 ? (
          <EmptyState
            title="دوار العُمد يجهز لك أحدث المقررات"
            description="تصفّح دليل أهل العلم أو جرّب البحث في جميع المواد."
            action={
              <Link to="/courses">
                <Button variant="sage" size="sm">افتح دوار العُمد</Button>
              </Link>
            }
          />
        ) : (
          <div className="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
            {featuredCoursesQ.data!.items.map((c) => (
              <CourseCard key={c.id} c={c} />
            ))}
          </div>
        )}
      </section>

      {/* 5. ELITE TEACHERS SHOWCASE («أهل العلم» — 1:1 Figma `teacher` section) */}
      <section className="mx-auto max-w-7xl px-3.5 sm:px-6 space-y-6">
        <div className="text-center space-y-2">
          <div className="flex items-center justify-center gap-3 sm:gap-6">
            <img src="/assets/075cf.png" alt="" width={90} height={68} className="h-10 sm:h-14 w-auto rotate-180 object-contain" />
            <h2 className="font-display text-2xl sm:text-4xl font-bold text-[#3d3d3d]">
              {SAIDI_DICTIONARY.public.teachersDirectory.title} — نخبة مدرسينا
            </h2>
            <img src="/assets/075cf.png" alt="" width={90} height={68} className="h-10 sm:h-14 w-auto rotate-180 object-contain" />
          </div>
          <img src="/assets/e99b1.png" alt="" width={619} height={140} className="mx-auto h-14 sm:h-20 w-full max-w-2xl object-contain" />
        </div>

        {featuredTeachersQ.isLoading ? (
          <SkeletonBlocks rows={2} />
        ) : (featuredTeachersQ.data?.items.length ?? 0) === 0 ? (
          <EmptyState title="نخبة أهل العلم قادمون قريبًا" />
        ) : (
          <div className="grid gap-6 md:grid-cols-3">
            {featuredTeachersQ.data!.items.map((t) => (
              <TeacherShowcaseCard key={t.teacherId} t={t} />
            ))}
          </div>
        )}

        <div className="text-center pt-2">
          <Link to="/teachers">
            <span className="inline-flex h-13 items-center justify-center rounded-[14px] bg-[#3d3d3d] px-8 text-base sm:text-lg font-semibold text-[#fffaec] hover:bg-[var(--color-navy)] transition-colors">
              عرض كل {SAIDI_DICTIONARY.public.teachersDirectory.title}
            </span>
          </Link>
        </div>
      </section>

      {/* 6. CORE VALUES (1:1 Figma `value` section) */}
      <section className="mx-auto max-w-6xl px-3.5 sm:px-6 space-y-8">
        <div className="flex justify-center">
          <div className="rounded-tl-[10px] rounded-tr-[30px] rounded-bl-[30px] rounded-br-[10px] bg-[#578e7e] px-8 sm:px-10 py-3.5 sm:py-4 text-center shadow-sm">
            <h2 className="font-display text-2xl sm:text-4xl font-bold text-[#fffaec]">قيمنا الأساسية</h2>
          </div>
        </div>

        <div className="grid gap-6 sm:grid-cols-2 lg:grid-cols-3">
          {coreValues.map((v) => (
            <div key={v.title} className="relative rounded-[32px] sm:rounded-[36px] bg-[#3d3d3d] p-1">
              <div className="translate-x-[-5px] translate-y-[-5px] rounded-[30px] sm:rounded-[34px] bg-[#578e7e] p-6 sm:p-7 text-center text-[#fffaec] min-h-44 sm:min-h-48 flex flex-col items-center justify-center gap-2 shadow-md">
                <h3 className="text-xl sm:text-2xl font-bold text-[#fffaec]">{v.title}</h3>
                <p className="text-sm text-[#fffaec]/90 leading-relaxed">{v.sub}</p>
              </div>
            </div>
          ))}
        </div>
      </section>

      {/* 7. SOLIDARITY BANNER (1:1 Figma `footer with palastine` — `91242.png`) */}
      <section className="mx-auto max-w-3xl px-3.5 sm:px-6">
        <div className="rounded-[25px] bg-[#ff1414]/42 border border-[#ff1414]/30 px-5 sm:px-6 py-5 flex flex-col sm:flex-row items-center justify-center gap-4 sm:gap-5 text-center sm:text-right">
          <img src="/assets/91242.png" alt="" width={110} height={92} className="h-18 sm:h-20 w-auto object-contain shrink-0" />
          <p className="text-base sm:text-lg font-bold text-[var(--color-navy)] leading-relaxed">
            متنساش يابو عمو تدعي لإخواتك في فلسطين — الدعاء بيغير القدر ودي أقل حاجة تقدمها لهم.
          </p>
        </div>
      </section>
    </div>
  )
}

/* ==================== P-02: PUBLIC COURSE CATALOG («دوار العُمد») ==================== */
export function CatalogPage() {
  const [params, setParams] = useSearchParams()
  const [mobileFilters, setMobileFilters] = useState(false)
  const q = params.get('q') ?? ''
  const grade = (params.get('grade') ?? '') as GradeLevel | ''
  const subject = params.get('subject') ?? ''
  const teacherId = params.get('teacherId') ?? ''
  const page = Math.max(1, Number(params.get('page') ?? 1))

  const teachersQ = useQuery({
    queryKey: ['public-teachers-filter'],
    queryFn: () => publicApi.listTeachers({ uiPage: 1, size: 50 }),
  })

  const coursesQ = useQuery({
    queryKey: ['public-courses', { q, grade, subject, teacherId, page }],
    queryFn: () =>
      publicApi.searchCourses({
        query: q,
        gradeLevel: grade,
        subject,
        teacherId,
        uiPage: page,
        size: 9,
      }),
  })

  const updateParam = (key: string, val: string) => {
    const next = new URLSearchParams(params)
    if (val) next.set(key, val)
    else next.delete(key)
    next.set('page', '1')
    setParams(next)
  }

  const filterControls = (
    <div className="space-y-4">
      <div>
        <label className="block text-xs font-bold text-[var(--color-navy)] mb-1">الصف الدراسي</label>
        <select
          value={grade}
          onChange={(e) => updateParam('grade', e.target.value)}
          className="w-full min-h-11 rounded-xl border border-[var(--color-line)] bg-white px-3 text-sm"
        >
          <option value="">كل الصفوف</option>
          <option value="SEC_1">الصف الأول الثانوي</option>
          <option value="SEC_2">الصف الثاني الثانوي</option>
          <option value="SEC_3">الصف الثالث الثانوي</option>
        </select>
      </div>
      <div>
        <label className="block text-xs font-bold text-[var(--color-navy)] mb-1">أبواب العلم (المادة)</label>
        <select
          value={subject}
          onChange={(e) => updateParam('subject', e.target.value)}
          className="w-full min-h-11 rounded-xl border border-[var(--color-line)] bg-white px-3 text-sm"
        >
          <option value="">كل المواد</option>
          {DEFAULT_SUBJECTS.map((s) => (
            <option key={s} value={s}>
              {s}
            </option>
          ))}
        </select>
      </div>
      <div>
        <label className="block text-xs font-bold text-[var(--color-navy)] mb-1">الأستاذ</label>
        <select
          value={teacherId}
          onChange={(e) => updateParam('teacherId', e.target.value)}
          className="w-full min-h-11 rounded-xl border border-[var(--color-line)] bg-white px-3 text-sm"
        >
          <option value="">كل أهل العلم</option>
          {(teachersQ.data?.items ?? []).map((t) => (
            <option key={t.teacherId} value={t.teacherId}>
              {t.displayName} ({t.subject})
            </option>
          ))}
        </select>
      </div>
      {(q || grade || subject || teacherId) && (
        <Button variant="ghost" size="sm" className="w-full" onClick={() => setParams(new URLSearchParams())}>
          إعادة ضبط الفلاتر
        </Button>
      )}
    </div>
  )

  return (
    <div className="mx-auto max-w-7xl px-3.5 sm:px-6 py-6 sm:py-8">
      <PageHeader
        title={SAIDI_DICTIONARY.public.catalog.title}
        subtitle={SAIDI_DICTIONARY.public.catalog.subtitle}
        breadcrumbs={[
          { label: SAIDI_DICTIONARY.public.home.title, to: '/' },
          { label: SAIDI_DICTIONARY.public.catalog.breadcrumbLabel },
        ]}
        actions={
          <Button variant="outline" size="sm" className="lg:hidden" onClick={() => setMobileFilters(true)}>
            <Filter className="size-4" /> تصفية النتائج
          </Button>
        }
      />

      <div className="grid gap-6 lg:grid-cols-12">
        <aside className="hidden lg:block lg:col-span-3">
          <Card tone="parchment" className="sticky top-24 space-y-4">
            <h2 className="font-extrabold text-[var(--color-navy)]">أبواب العلم والتصفية</h2>
            {filterControls}
          </Card>
        </aside>

        <div className="lg:col-span-9 space-y-5">
          <div className="relative">
            <Search className="size-4 text-[var(--color-muted)] absolute start-4 top-1/2 -translate-y-1/2 pointer-events-none" />
            <input
              type="search"
              value={q}
              onChange={(e) => updateParam('q', e.target.value)}
              placeholder={SAIDI_DICTIONARY.public.searchPlaceholder}
              aria-label="بحث في دوار العمد"
              className="h-12 w-full rounded-[var(--radius-md)] border border-[var(--color-line)] bg-white ps-11 pe-4 text-sm"
            />
          </div>

          {coursesQ.isLoading ? (
            <SkeletonBlocks rows={3} />
          ) : coursesQ.isError ? (
            <ErrorState message={getArabicErrorMessage(coursesQ.error)} onRetry={() => coursesQ.refetch()} />
          ) : (coursesQ.data?.items.length ?? 0) === 0 ? (
            <EmptyState
              title="مفيش مقررات منشورة مطابقة للبحث حاليًا"
              description="جرّب تغيير الصف الدراسي أو المادة أو إزالة الفلاتر لعرض جميع المقررات المتاحة."
              action={
                <Button variant="outline" size="sm" onClick={() => setParams(new URLSearchParams())}>
                  عرض كل المقررات
                </Button>
              }
            />
          ) : (
            <>
              <div className="grid gap-5 sm:grid-cols-2 xl:grid-cols-3">
                {coursesQ.data!.items.map((c) => (
                  <CourseCard key={c.id} c={c} />
                ))}
              </div>
              <Pagination
                page={coursesQ.data!.uiPage}
                pageSize={coursesQ.data!.size}
                total={coursesQ.data!.totalElements}
                onPageChange={(nextUiPage) => {
                  const n = new URLSearchParams(params)
                  n.set('page', String(nextUiPage))
                  setParams(n)
                }}
              />
            </>
          )}
        </div>
      </div>

      <Modal
        open={mobileFilters}
        onClose={() => setMobileFilters(false)}
        title="تصفية دوار العُمد"
        footer={<Button onClick={() => setMobileFilters(false)}>عرض النتائج</Button>}
      >
        {filterControls}
      </Modal>
    </div>
  )
}

/* ==================== P-03A: PUBLIC TEACHERS DIRECTORY («أهل العلم») ==================== */
export function TeachersDirectoryPage() {
  const [params, setParams] = useSearchParams()
  const q = params.get('q') ?? ''
  const subject = params.get('subject') ?? ''
  const page = Math.max(1, Number(params.get('page') ?? 1))

  const teachersQ = useQuery({
    queryKey: ['public-teachers-dir', { q, subject, page }],
    queryFn: () => publicApi.listTeachers({ query: q, subject, uiPage: page, size: 9 }),
  })

  const updateParam = (key: string, val: string) => {
    const next = new URLSearchParams(params)
    if (val) next.set(key, val)
    else next.delete(key)
    next.set('page', '1')
    setParams(next)
  }

  return (
    <div className="mx-auto max-w-7xl px-3.5 sm:px-6 py-6 sm:py-8 space-y-6">
      <PageHeader
        title={SAIDI_DICTIONARY.public.teachersDirectory.title}
        subtitle={SAIDI_DICTIONARY.public.teachersDirectory.subtitle}
        breadcrumbs={[
          { label: SAIDI_DICTIONARY.public.home.title, to: '/' },
          { label: SAIDI_DICTIONARY.public.teachersDirectory.breadcrumbLabel },
        ]}
      />

      <div className="grid gap-3 sm:grid-cols-12">
        <div className="relative sm:col-span-8">
          <Search className="size-4 text-[var(--color-muted)] absolute start-4 top-1/2 -translate-y-1/2 pointer-events-none" />
          <input
            type="search"
            value={q}
            onChange={(e) => updateParam('q', e.target.value)}
            placeholder="ابحث باسم الأستاذ أو التخصص..."
            className="h-12 w-full rounded-[var(--radius-md)] border border-[var(--color-line)] bg-white ps-11 pe-4 text-sm"
          />
        </div>
        <select
          value={subject}
          onChange={(e) => updateParam('subject', e.target.value)}
          aria-label="تصفية بالمادة"
          className="sm:col-span-4 h-12 rounded-[var(--radius-md)] border border-[var(--color-line)] bg-white px-3.5 text-sm"
        >
          <option value="">كل المواد العلمية</option>
          {DEFAULT_SUBJECTS.map((s) => (
            <option key={s} value={s}>
              {s}
            </option>
          ))}
        </select>
      </div>

      {teachersQ.isLoading ? (
        <SkeletonBlocks rows={3} />
      ) : teachersQ.isError ? (
        <ErrorState message={getArabicErrorMessage(teachersQ.error)} onRetry={() => teachersQ.refetch()} />
      ) : (teachersQ.data?.items.length ?? 0) === 0 ? (
        <EmptyState
          title="لا يوجد أساتذة مطابقون للبحث"
          action={
            <Button variant="outline" size="sm" onClick={() => setParams(new URLSearchParams())}>
              عرض جميع أهل العلم
            </Button>
          }
        />
      ) : (
        <>
          <div className="grid gap-6 sm:grid-cols-2 lg:grid-cols-3">
            {teachersQ.data!.items.map((t) => (
              <TeacherShowcaseCard key={t.teacherId} t={t} />
            ))}
          </div>
          <Pagination
            page={teachersQ.data!.uiPage}
            pageSize={teachersQ.data!.size}
            total={teachersQ.data!.totalElements}
            onPageChange={(nextPage) => {
              const n = new URLSearchParams(params)
              n.set('page', String(nextPage))
              setParams(n)
            }}
          />
        </>
      )}
    </div>
  )
}

/* ==================== P-03B: PUBLIC TEACHER STOREFRONT («سيرة الأستاذ») ==================== */
export function TeacherStorefrontPage() {
  const { slug = '' } = useParams()

  const teacherQ = useQuery({
    queryKey: ['public-teacher', slug],
    queryFn: () => publicApi.getTeacherBySlug(slug),
    enabled: Boolean(slug),
  })

  const teacherId = teacherQ.data?.teacherId

  const coursesQ = useQuery({
    queryKey: ['public-teacher-courses', teacherId],
    queryFn: () => publicApi.searchCourses({ teacherId, uiPage: 1, size: 24 }),
    enabled: Boolean(teacherId),
  })

  const pathsQ = useQuery({
    queryKey: ['public-teacher-paths', teacherId],
    queryFn: () => publicApi.searchLearningPaths(teacherId, 1, 12),
    enabled: Boolean(teacherId),
  })

  if (teacherQ.isLoading) {
    return (
      <div className="mx-auto max-w-6xl p-4 sm:p-8">
        <SkeletonBlocks rows={3} />
      </div>
    )
  }

  if (teacherQ.isError || !teacherQ.data) {
    return (
      <div className="mx-auto max-w-4xl p-4 sm:p-8">
        <ErrorState message={getArabicErrorMessage(teacherQ.error)} onRetry={() => teacherQ.refetch()} />
      </div>
    )
  }

  const teacher = teacherQ.data
  const courses = coursesQ.data?.items ?? []
  const paths = pathsQ.data?.items ?? []

  return (
    <div className="mx-auto max-w-7xl px-3.5 sm:px-6 py-6 sm:py-8 space-y-10">
      <div className="rounded-[26px] sm:rounded-[30px] bg-[var(--color-navy)] text-[#fffaec] p-6 sm:p-10 grid gap-6 md:grid-cols-12 items-center shadow-[var(--shadow-card)]">
        <div className="md:col-span-3 flex justify-center">
          <div className="rounded-3xl bg-[var(--color-sage)] p-3">
            <img
              src={resolveMediaUrl(teacher.avatarKey, '/assets/7048c.png') ?? '/assets/7048c.png'}
              alt={teacher.displayName}
              width={180}
              height={180}
              onError={(e) => {
                if (!e.currentTarget.src.endsWith('/assets/7048c.png')) {
                  e.currentTarget.src = '/assets/7048c.png'
                }
              }}
              className="size-36 sm:size-40 object-contain rounded-2xl"
            />
          </div>
        </div>
        <div className="md:col-span-9 space-y-3 text-center md:text-right">
          <div className="flex flex-wrap justify-center md:justify-start gap-2">
            <Badge tone="sage">{teacher.subject}</Badge>
            <Badge tone="info">{formatNumber(teacher.publishedCoursesCount)} مقررات منشورة</Badge>
          </div>
          <h1 className="font-display text-2xl sm:text-4xl font-black text-[#f5ecd5]">{teacher.displayName}</h1>
          {teacher.bio && <p className="text-sm sm:text-base text-[#fffaec]/90 leading-relaxed max-w-3xl">{teacher.bio}</p>}
        </div>
      </div>

      {paths.length > 0 && (
        <section className="space-y-4">
          <h2 className="text-xl sm:text-2xl font-extrabold text-[var(--color-navy)]">
            {SAIDI_DICTIONARY.public.learningPath.title} — المسارات التعليمية
          </h2>
          <div className="grid gap-4 md:grid-cols-2">
            {paths.map((p) => (
              <Card key={p.id} tone="parchment" className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
                <div className="space-y-1">
                  <h3 className="text-lg font-extrabold text-[var(--color-navy)]">{p.title}</h3>
                  {p.description && <p className="text-sm text-[var(--color-muted)]">{p.description}</p>}
                  <span className="text-xs font-bold text-[var(--color-sage-dark)]">
                    يضم {formatNumber(p.coursesCount)} مقررات مرتبة
                  </span>
                </div>
                <Link to={`/paths/${p.id}`}>
                  <Button variant="primary" size="sm" className="w-full sm:w-auto">
                    عرض المسار
                  </Button>
                </Link>
              </Card>
            ))}
          </div>
        </section>
      )}

      <section className="space-y-4">
        <h2 className="text-xl sm:text-2xl font-extrabold text-[var(--color-navy)]">
          المقررات المنشورة ({formatNumber(courses.length)})
        </h2>
        {coursesQ.isLoading ? (
          <SkeletonBlocks rows={2} />
        ) : courses.length === 0 ? (
          <EmptyState title="لا توجد مقررات منشورة لهذا الأستاذ حاليًا" />
        ) : (
          <div className="grid gap-5 sm:grid-cols-2 lg:grid-cols-3">
            {courses.map((c) => (
              <CourseCard key={c.id} c={c} />
            ))}
          </div>
        )}
      </section>
    </div>
  )
}

/* ==================== P-04: COURSE DETAILS & LIVE FREE PREVIEW («بطاقة المقرر») ==================== */
export function CourseDetailPage() {
  const { courseId = '' } = useParams()
  const { user } = useAuth()
  const [previewTarget, setPreviewTarget] = useState<{ id: string; title: string } | null>(null)
  const [previewPlayback, setPreviewPlayback] = useState<LessonPlaybackDto | null>(null)
  const [previewErr, setPreviewErr] = useState<string | null>(null)
  const [previewLoading, setPreviewLoading] = useState(false)

  const courseQ = useQuery({
    queryKey: ['public-course', courseId],
    queryFn: () => publicApi.getCourseDetail(courseId),
    enabled: Boolean(courseId),
  })

  const openPreview = async (lessonId: string, title: string) => {
    setPreviewTarget({ id: lessonId, title })
    setPreviewPlayback(null)
    setPreviewErr(null)
    setPreviewLoading(true)
    try {
      const pb = await publicApi.requestPreviewPlayback(courseId, lessonId)
      setPreviewPlayback(pb)
    } catch (err) {
      setPreviewErr(getArabicErrorMessage(err))
    } finally {
      setPreviewLoading(false)
    }
  }

  if (courseQ.isLoading) {
    return (
      <div className="mx-auto max-w-6xl p-4 sm:p-8">
        <SkeletonBlocks rows={4} />
      </div>
    )
  }

  if (courseQ.isError || !courseQ.data) {
    return (
      <div className="mx-auto max-w-4xl p-4 sm:p-8">
        <ErrorState message={getArabicErrorMessage(courseQ.error)} onRetry={() => courseQ.refetch()} />
      </div>
    )
  }

  const c = courseQ.data
  const totalLessons = c.sections.reduce((acc, s) => acc + s.lessons.length, 0)
  const priceText = c.priceFormatted || formatEGP(minorToEgp(c.priceMinor))

  return (
    <div className="mx-auto max-w-7xl px-3.5 sm:px-6 py-6 sm:py-8 space-y-6 sm:space-y-8">
      <PageHeader
        title={c.title}
        subtitle={c.description ?? SAIDI_DICTIONARY.public.courseDetail.subtitle}
        breadcrumbs={[
          { label: SAIDI_DICTIONARY.public.home.title, to: '/' },
          { label: SAIDI_DICTIONARY.public.catalog.title, to: '/courses' },
          { label: c.title },
        ]}
      />

      <div className="grid gap-6 lg:gap-8 lg:grid-cols-12 items-start">
        <div className="lg:col-span-8 space-y-4">
          <Alert tone="info" title="المحتوى المحمي واشتراك المقرر">
            الدروس المميزة بعلامة <strong>معاينة مجانية</strong> متاحة للمشاهدة التجريبية الآن. باقي الدروس والملازم
            والامتحانات تُفتح فور تفعيل كود الاشتراك في حسابك.
          </Alert>

          <h2 className="text-lg sm:text-xl font-extrabold text-[var(--color-navy)]">
            شجرة المنهج ({formatNumber(totalLessons)} دروس)
          </h2>

          {c.sections.length === 0 ? (
            <EmptyState title="جاري تجهيز أبواب المنهج لهذا المقرر" />
          ) : (
            <div className="space-y-4">
              {c.sections.map((sec, sIdx) => (
                <Card key={sec.id} className="space-y-3">
                  <div className="flex items-center justify-between gap-2 border-b border-[var(--color-line)] pb-2.5">
                    <h3 className="font-extrabold text-[var(--color-navy)]">
                      الباب {formatNumber(sIdx + 1)}: {sec.title}
                    </h3>
                    <Badge tone="neutral">{formatNumber(sec.lessons.length)} دروس</Badge>
                  </div>
                  <ul className="divide-y divide-[var(--color-line)]/50">
                    {sec.lessons.map((l) => {
                      const thumbUrl = resolveMediaUrl(l.thumbnailKey)
                      const isReading = l.deliveryType === 'READING'
                      return (
                        <li key={l.id} className="py-3 flex flex-wrap items-center justify-between gap-2 text-sm">
                          <div className="flex flex-wrap items-center gap-2 min-w-0">
                            {thumbUrl ? (
                              <img
                                src={thumbUrl}
                                alt=""
                                className="size-9 rounded-lg object-cover border border-[var(--color-line)] shrink-0"
                              />
                            ) : l.freePreview ? (
                              <PlayCircle className="size-5 text-[var(--color-sage)] shrink-0" />
                            ) : (
                              <Lock className="size-4 text-[var(--color-muted)] shrink-0" />
                            )}
                            <span className="font-semibold text-[var(--color-ink)]">{l.title}</span>
                            {isReading && <Badge tone="info">درس قراءة وملازم</Badge>}
                            {l.durationSec ? (
                              <span className="text-xs text-[var(--color-muted)] ltr">
                                ({formatDuration(l.durationSec)})
                              </span>
                            ) : null}
                            <Badge tone={l.freePreview ? 'sage' : 'neutral'}>
                              {l.freePreview ? 'معاينة مجانية' : 'محمي للمشتركين'}
                            </Badge>
                          </div>
                          {l.freePreview && !isReading ? (
                            <Button variant="sage" size="sm" onClick={() => openPreview(l.id, l.title)}>
                              <Eye className="size-4" /> تشغيل المعاينة
                            </Button>
                          ) : l.freePreview && isReading ? (
                            <Badge tone="sage">درس قراءة مفتوح للمشتركين</Badge>
                          ) : (
                            <span className="text-xs text-[var(--color-muted)]">يُفتح بعد تفعيل الاشتراك</span>
                          )}
                        </li>
                      )
                    })}
                  </ul>
                </Card>
              ))}
            </div>
          )}
        </div>

        <aside className="lg:col-span-4">
          <Card tone="parchment" className="lg:sticky lg:top-24 space-y-5">
            <div className="rounded-2xl bg-white p-4 flex justify-center">
              <img
                src={resolveMediaUrl(c.coverKey, '/assets/eaddf.png') ?? '/assets/eaddf.png'}
                alt=""
                onError={(e) => {
                  if (!e.currentTarget.src.endsWith('/assets/eaddf.png')) {
                    e.currentTarget.src = '/assets/eaddf.png'
                  }
                }}
                className="h-36 w-auto object-contain"
              />
            </div>
            <div className="flex items-baseline justify-between">
              <span className="text-sm font-bold text-[var(--color-muted)]">سعر الاشتراك</span>
              <span className="text-2xl sm:text-3xl font-extrabold text-[var(--color-navy)]">{priceText}</span>
            </div>
            <div className="space-y-1.5 text-sm">
              <p className="flex justify-between gap-2">
                <span className="text-[var(--color-muted)]">الأستاذ:</span>
                <Link to={`/teachers/${c.teacherSlug}`} className="font-bold text-[var(--color-royal)] hover:underline">
                  {c.teacherName}
                </Link>
              </p>
              <p className="flex justify-between gap-2">
                <span className="text-[var(--color-muted)]">الصف الدراسي:</span>
                <span className="font-bold">{GRADE_LABELS[c.gradeLevel]}</span>
              </p>
              <p className="flex justify-between gap-2">
                <span className="text-[var(--color-muted)]">المادة:</span>
                <span className="font-bold">{c.subject}</span>
              </p>
              <p className="flex justify-between gap-2">
                <span className="text-[var(--color-muted)]">عدد الدروس:</span>
                <span className="font-bold">{formatNumber(totalLessons)} دروس</span>
              </p>
            </div>

            {user?.role === 'STUDENT' ? (
              <div className="space-y-2">
                <Link to="/student/courses#redeem" className="block">
                  <Button variant="primary" size="lg" className="w-full">
                    <Ticket className="size-5" /> اشترك بكود تفعيل
                  </Button>
                </Link>
                <Link to={`/student/courses/${c.id}`} className="block">
                  <Button variant="outline" size="md" className="w-full">
                    افتح في {SAIDI_DICTIONARY.student.courseSyllabus.title}
                  </Button>
                </Link>
              </div>
            ) : (
              <div className="space-y-2">
                <Link to={`/login?intent=redeem&course=${c.id}`} className="block">
                  <Button variant="primary" size="lg" className="w-full">
                    <Ticket className="size-5" /> ادخل من {SAIDI_DICTIONARY.auth.login.title} للتفعيل
                  </Button>
                </Link>
                <Link to="/register" className="block">
                  <Button variant="secondary" size="md" className="w-full">
                    طالب جديد؟ {SAIDI_DICTIONARY.auth.register.title}
                  </Button>
                </Link>
              </div>
            )}
          </Card>
        </aside>
      </div>

      <Modal
        open={Boolean(previewTarget)}
        onClose={() => setPreviewTarget(null)}
        title={`معاينة مجانية: ${previewTarget?.title ?? ''}`}
        maxWidthClass="sm:max-w-2xl"
        footer={<Button onClick={() => setPreviewTarget(null)}>إغلاق المعاينة</Button>}
      >
        {previewLoading ? (
          <SkeletonBlocks rows={2} />
        ) : previewErr ? (
          <Alert tone="danger">{previewErr}</Alert>
        ) : previewPlayback ? (
          <PreviewHlsPlayer playback={previewPlayback} />
        ) : null}
      </Modal>
    </div>
  )
}

/* ==================== P-05: LEARNING PATH DETAILS («مشوارك العلمي») ==================== */
export function PathDetailPage() {
  const { pathId = '' } = useParams()
  const pathQ = useQuery({
    queryKey: ['public-path', pathId],
    queryFn: () => publicApi.getLearningPathDetail(pathId),
    enabled: Boolean(pathId),
  })

  if (pathQ.isLoading) {
    return (
      <div className="mx-auto max-w-5xl p-4 sm:p-8">
        <SkeletonBlocks rows={3} />
      </div>
    )
  }

  if (pathQ.isError || !pathQ.data) {
    return (
      <div className="mx-auto max-w-4xl p-4 sm:p-8">
        <ErrorState message={getArabicErrorMessage(pathQ.error)} onRetry={() => pathQ.refetch()} />
      </div>
    )
  }

  const path = pathQ.data

  return (
    <div className="mx-auto max-w-5xl px-3.5 sm:px-6 py-6 sm:py-8 space-y-6">
      <PageHeader
        title={path.title}
        subtitle={`${path.description || SAIDI_DICTIONARY.public.learningPath.subtitle} — بإشراف ${path.teacherName}`}
        breadcrumbs={[
          { label: SAIDI_DICTIONARY.public.home.title, to: '/' },
          { label: SAIDI_DICTIONARY.public.catalog.title, to: '/courses' },
          { label: path.title },
        ]}
      />

      <Alert tone="info" title="خطة التدرج المقترحة في مشوارك العلمي">
        ادرس المقررات التالية بالترتيب الموضّح لضمان استيعاب الأساسيات قبل الانتقال للوحدات المتقدمة.
      </Alert>

      <ol className="space-y-4">
        {path.courses.map((c, idx) => (
          <li key={c.id}>
            <Card className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
              <div className="flex items-start gap-3.5 sm:gap-4">
                <span className="grid size-10 shrink-0 place-items-center rounded-full bg-[var(--color-navy)] text-[#fffaec] font-extrabold">
                  {formatNumber(idx + 1)}
                </span>
                <img
                  src={resolveMediaUrl(c.coverKey, '/assets/eaddf.png') ?? '/assets/eaddf.png'}
                  alt=""
                  onError={(e) => {
                    if (!e.currentTarget.src.endsWith('/assets/eaddf.png')) {
                      e.currentTarget.src = '/assets/eaddf.png'
                    }
                  }}
                  className="hidden sm:block size-14 rounded-xl object-cover border border-[var(--color-line)] bg-[var(--color-parchment)] shrink-0"
                />
                <div className="space-y-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <h2 className="text-base sm:text-lg font-extrabold text-[var(--color-navy)]">{c.title}</h2>
                    <Badge tone="sage">{GRADE_LABELS[c.gradeLevel]}</Badge>
                  </div>
                  {c.description && <p className="text-sm text-[var(--color-muted)]">{c.description}</p>}
                  <span className="text-xs font-bold text-[var(--color-charcoal)]">
                    {c.priceFormatted || formatEGP(minorToEgp(c.priceMinor))}
                  </span>
                </div>
              </div>
              <Link to={`/courses/${c.id}`} className="shrink-0 w-full sm:w-auto">
                <Button variant="primary" size="sm" className="w-full sm:w-auto">
                  <BookOpen className="size-4" /> عرض {SAIDI_DICTIONARY.public.courseDetail.title}
                </Button>
              </Link>
            </Card>
          </li>
        ))}
      </ol>
    </div>
  )
}
