package com.elsaidi.TalebSaidi.identity.application;

import java.util.UUID;

/**
 * Port for purging personal student operational records (devices, lesson progress, notifications)
 * during D-012 self-service account deletion while keeping financial/academic FK history intact.
 */
public interface StudentDataErasurePort {

    void erasePersonalActivityData(UUID studentId);
}
