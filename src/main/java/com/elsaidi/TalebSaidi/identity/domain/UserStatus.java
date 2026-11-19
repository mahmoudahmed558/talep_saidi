package com.elsaidi.TalebSaidi.identity.domain;

/**
 * Account lifecycle statuses mapped directly to {@code users.status} in V001__identity.sql.
 */
public enum UserStatus {
    PENDING,
    ACTIVE,
    SUSPENDED,
    DELETED
}
