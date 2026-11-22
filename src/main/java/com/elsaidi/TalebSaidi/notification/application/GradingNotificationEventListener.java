package com.elsaidi.TalebSaidi.notification.application;

import com.elsaidi.TalebSaidi.grading.domain.AttemptManualGradingCompletedEvent;
import com.elsaidi.TalebSaidi.grading.domain.ExamScoreAdjustedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Decoupled event listener receiving grading completion and score adjustment domain events (GRD-005, BR-12).
 * Writes targeted notifications into the {@code notifications} table for the affected students.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GradingNotificationEventListener {

    private final GradingNotificationWriter notificationWriter;

    @EventListener
    public void onGradingCompleted(AttemptManualGradingCompletedEvent event) {
        notificationWriter.recordGradingCompletedNotification(event);
        log.info("NOTIFICATION_RECORDED type=ASSESSMENT_GRADED studentId={} examId={} attemptId={}",
                event.studentId(), event.examId(), event.attemptId());
    }

    @EventListener
    public void onScoreAdjusted(ExamScoreAdjustedEvent event) {
        notificationWriter.recordScoreAdjustedNotification(event);
        log.info("NOTIFICATION_RECORDED type=SCORE_ADJUSTED studentId={} examId={} attemptId={} questionId={}",
                event.studentId(), event.examId(), event.attemptId(), event.examQuestionId());
    }
}
