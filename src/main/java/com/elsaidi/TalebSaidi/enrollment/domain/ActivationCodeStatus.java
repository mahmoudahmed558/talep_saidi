package com.elsaidi.TalebSaidi.enrollment.domain;

/**
 * Lifecycle status of a single-use course activation code (V003__enrollment_learning.sql, ENR-002, BR-05).
 */
public enum ActivationCodeStatus {
    NEW,
    USED,
    REVOKED
}
