package com.elsaidi.TalebSaidi.teacherspace.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Assistant membership entity linking a staff user strictly to a single teacher space (TEN-002, BR-03).
 * Mapped to {@code teacher_staff} in V001__identity.sql.
 * Enforces UNIQUE constraint on {@code staff_user_id} preventing any assistant from serving multiple teachers.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "teacher_staff")
public class TeacherStaff {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "teacher_id", nullable = false)
    private UUID teacherId;

    @Column(name = "staff_user_id", nullable = false, unique = true)
    private UUID staffUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private StaffStatus status = StaffStatus.ACTIVE;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    private TeacherStaff(UUID teacherId, UUID staffUserId) {
        this.teacherId = Objects.requireNonNull(teacherId, "teacherId must not be null");
        this.staffUserId = Objects.requireNonNull(staffUserId, "staffUserId must not be null");
        if (teacherId.equals(staffUserId)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Teacher cannot be added as their own assistant");
        }
        this.status = StaffStatus.ACTIVE;
        this.createdAt = Instant.now();
    }

    public static TeacherStaff create(UUID teacherId, UUID staffUserId) {
        return new TeacherStaff(teacherId, staffUserId);
    }

    public void disable() {
        this.status = StaffStatus.SUSPENDED;
    }

    public void enable() {
        this.status = StaffStatus.ACTIVE;
    }

    public boolean isActive() {
        return this.status == StaffStatus.ACTIVE;
    }
}
