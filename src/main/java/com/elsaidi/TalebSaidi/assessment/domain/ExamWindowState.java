package com.elsaidi.TalebSaidi.assessment.domain;

/**
 * Runtime availability window state computed server-side from {@code startsAt}, {@code endsAt}, and current UTC time.
 */
public enum ExamWindowState {
    UPCOMING,
    OPEN,
    CLOSED
}
