import { Link } from 'react-router-dom'
import { ShieldCheck, Lock, UserCheck, FileText, Trash2, Scale } from 'lucide-react'
import { SUPPORT_CONTACT } from '@/api/config'
import { Card, Button } from '@/components/ui'

/**
 * Public Arabic Privacy Policy & Terms of Use Page (REL-001, final.pdf pp. 93-95 & 143).
 * Aligned with Egyptian Personal Data Protection Law No. 151 of 2020 + Minor/Guardian Notice + D-012 Self-Deletion.
 */
export function LegalPolicyPage() {
  return (
    <div className="mx-auto max-w-4xl px-4 sm:px-6 py-8 sm:py-12 space-y-6">
      <div className="rounded-2xl bg-[var(--color-navy)] text-[#fffaec] p-6 sm:p-8 shadow-md space-y-3">
        <div className="inline-flex items-center gap-2 rounded-full bg-white/10 px-3.5 py-1 text-xs font-extrabold text-[#f5ecd5]">
          <Scale className="size-4" aria-hidden />
          متوافق مع قانون حماية البيانات الشخصية المصري رقم ١٥١ لسنة ٢٠٢٠
        </div>
        <h1 className="font-display text-2xl sm:text-3xl font-extrabold">
          سياسة الخصوصية وشروط الاستخدام — منصة طالب صعيدي
        </h1>
        <p className="text-sm sm:text-base text-[#fffaec]/85 leading-relaxed">
          عهد الأمانة في «دار العلم»: نوضح لك بلسان عربي مبين كيف نصون بياناتك وبيانات أولياء الأمور، وما لك من حقوق كاملة
          في الاطلاع والحذف الذاتي، وضوابط الأمان وحماية المحتوى العلمي.
        </p>
      </div>

      <div className="grid gap-4 sm:grid-cols-2">
        <Card className="p-5 space-y-2.5">
          <div className="flex items-center gap-2.5 text-[var(--color-navy)]">
            <UserCheck className="size-5 shrink-0" aria-hidden />
            <h2 className="font-display text-lg font-extrabold">١. إقرار ولي الأمر لطلاب الثانوية</h2>
          </div>
          <p className="text-sm text-[var(--color-muted)] leading-relaxed">
            المنصة مخصصة لطلاب المرحلة الثانوية (الأول والثاني والثالث الثانوي). يُعد إتمام التسجيل وتوثيق الهاتف برمز
            التحقق <span className="font-latin font-bold">OTP</span> إقراراً بأن الالتحاق تم بعلم وموافقة ولي الأمر الشرعي،
            ولولي الأمر حق مراجعة أو طلب حذف الحساب في أي وقت عبر «باب العون».
          </p>
        </Card>

        <Card className="p-5 space-y-2.5">
          <div className="flex items-center gap-2.5 text-[var(--color-navy)]">
            <ShieldCheck className="size-5 shrink-0" aria-hidden />
            <h2 className="font-display text-lg font-extrabold">٢. تقليل البيانات وعدم المشاركة</h2>
          </div>
          <p className="text-sm text-[var(--color-muted)] leading-relaxed">
            نجمع فقط الاسم، رقم الهاتف المصري الموثق، الصف، والمحافظة لتشغيل حسابك الدراسي، مع بصمة جهاز مشفرة لمنع سرقة
            الحساب. لا نطلب بطاقات بنكية في هذه المرحلة ولا نبيع بيانات الطلاب لأي جهة إعلانية إطلاقاً.
          </p>
        </Card>

        <Card className="p-5 space-y-2.5">
          <div className="flex items-center gap-2.5 text-[var(--color-navy)]">
            <Lock className="size-5 shrink-0" aria-hidden />
            <h2 className="font-display text-lg font-extrabold">٣. التشفير وتقنيع الهواتف</h2>
          </div>
          <p className="text-sm text-[var(--color-muted)] leading-relaxed">
            تُشفر كلمات المرور بخوارزمية <span className="font-latin font-bold">BCrypt</span> والرموز بـ{' '}
            <span className="font-latin font-bold">SHA-256</span>، وتُقنّع أرقام الهواتف تلقائياً (مثل{' '}
            <span className="ltr font-latin font-bold">010****5678</span>) أمام المعاونين والدعم الفني وفي سجلات التشغيل.
          </p>
        </Card>

        <Card className="p-5 space-y-2.5">
          <div className="flex items-center gap-2.5 text-[var(--color-navy)]">
            <Trash2 className="size-5 shrink-0" aria-hidden />
            <h2 className="font-display text-lg font-extrabold">٤. حق الحذف الذاتي الفوري (D-012)</h2>
          </div>
          <p className="text-sm text-[var(--color-muted)] leading-relaxed">
            عملاً بالقانون ١٥١ لسنة ٢٠٢٠، يمكنك في أي وقت من صفحة «ضبط حسابك» تنفيذ الحذف الذاتي الفوري لحسابك ومسح أجهزتك
            وتقدمك وإشعاراتك وإخفاء هويتك بعد تأكيد كلمة المرور.
          </p>
        </Card>
      </div>

      <Card className="p-6 space-y-4">
        <div className="flex items-center gap-2.5 text-[var(--color-navy)]">
          <FileText className="size-5 shrink-0" aria-hidden />
          <h2 className="font-display text-xl font-extrabold">٥. شروط الاستخدام العادل وحماية المحتوى والامتحانات</h2>
        </div>
        <ul className="list-disc ps-5 space-y-2 text-sm text-[var(--color-ink)] leading-relaxed">
          <li>
            <strong>وحدة الحساب والجهاز (BR-04):</strong> الحساب مخصص لطالب واحد فقط بجلسة نشطة واحدة وجهاز مسجل. عند تغيير
            هاتفك، تواصل مع «باب العون» لإعادة ضبط الجهاز رسمياً.
          </li>
          <li>
            <strong>حماية المحاضرات والملازم (MED-007):</strong> تعمل الحصص والملازم بروابط موقعة قصيرة الصلاحية وعلامة مائية
            متحركة؛ يُحظر تصوير الشاشة أو إعادة نشر المحتوى خارج المنصة حفاظاً على أمانة العلم وحقوق الأساتذة.
          </li>
          <li>
            <strong>أكواد التفعيل الفردية (BR-05):</strong> كل كود تفعيل صالح للاستخدام مرة واحدة فقط لطالب واحد ومقرر محدد.
          </li>
          <li>
            <strong>نزاهة اللجان الامتحانية (BR-06..BR-11):</strong> تُحتسب مواعيد اللجان والعد التنازلي وفق ساعة الخادم
            المرجعية، مع حفظ تلقائي مستمر لإجاباتك أثناء الحل.
          </li>
        </ul>

        <div className="rounded-xl bg-[var(--color-surface-warm)] border border-[var(--color-line)] p-4 text-sm text-[var(--color-navy)] space-y-1">
          <p className="font-extrabold">قنوات التواصل الرسمية ومسؤول حماية البيانات (باب العون):</p>
          <p>
            البريد الرسمي:{' '}
            <a href={SUPPORT_CONTACT.emailHref} className="ltr font-bold underline underline-offset-2">
              {SUPPORT_CONTACT.email}
            </a>
          </p>
          <p>
            واتساب وهاتف:{' '}
            <a href={SUPPORT_CONTACT.phoneHref} className="ltr font-bold underline underline-offset-2">
              {SUPPORT_CONTACT.phone}
            </a>
            {' — '}
            <a
              href={SUPPORT_CONTACT.whatsappUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="font-bold underline underline-offset-2"
            >
              راسلنا على واتساب
            </a>
          </p>
        </div>

        <div className="pt-2 flex flex-wrap items-center justify-between gap-3 border-t border-black/10">
          <span className="text-xs text-[var(--color-muted)]">
            آخر تحديث للوثيقة القانونية: ٢٧ نوفمبر ٢٠٢٦ — الإصدار v1.0-MVP
          </span>
          <div className="flex flex-wrap gap-2">
            <Link to="/register">
              <Button variant="sage" size="sm">الالتحاق بالدار</Button>
            </Link>
            <Link to="/">
              <Button variant="secondary" size="sm">العودة للرئيسية</Button>
            </Link>
          </div>
        </div>
      </Card>
    </div>
  )
}
