package com.elsaidi.TalebSaidi.notification.application;

import com.elsaidi.TalebSaidi.catalog.api.CourseAdminGovernanceEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Decoupled listener delivering in-app notifications to the owning teacher whenever Super Admin
 * imposes or lifts an emergency suspension on one of their courses (Wave 07 — ISS-01).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminGovernanceNotificationListener {

    private final NotificationRepository notificationRepository;

    @EventListener
    public void onCourseGovernanceEvent(CourseAdminGovernanceEvent event) {
        try {
            String type = event.suspended() ? "COURSE_EMERGENCY_SUSPENDED" : "COURSE_SUSPENSION_LIFTED";
            String title = event.suspended()
                    ? "تنبيه إداري: تعليق طارئ لمقرر «" + event.courseTitle() + "»"
                    : "إشعار إداري: رفع التعليق الطارئ عن مقرر «" + event.courseTitle() + "»";
            String body = event.suspended()
                    ? "تم إخفاء المقرر مؤقتًا بقرار إداري طارئ دون حذف أو أرشفة محتواه. السبب: " + event.reason()
                    : "تمت إعادة إتاحة المقرر ورفع التعليق الإداري الطارئ. الملاحظة: " + event.reason();

            notificationRepository.createNotification(
                    event.teacherId(),
                    type,
                    title,
                    body,
                    Map.of(
                            "courseId", event.courseId().toString(),
                            "suspended", event.suspended()
                    ),
                    event.occurredAt()
            );
        } catch (Exception ex) {
            log.warn("Failed to deliver owner governance notification for courseId={}: {}",
                    event.courseId(), ex.getMessage());
        }
    }
}
