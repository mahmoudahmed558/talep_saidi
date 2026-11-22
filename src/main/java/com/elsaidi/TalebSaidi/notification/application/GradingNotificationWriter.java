package com.elsaidi.TalebSaidi.notification.application;

import com.elsaidi.TalebSaidi.grading.domain.AttemptManualGradingCompletedEvent;
import com.elsaidi.TalebSaidi.grading.domain.ExamScoreAdjustedEvent;

/**
 * Port for persisting student grading and score adjustment notifications (GRD-005, BR-12).
 */
public interface GradingNotificationWriter {

    void recordGradingCompletedNotification(AttemptManualGradingCompletedEvent event);

    void recordScoreAdjustedNotification(ExamScoreAdjustedEvent event);
}
