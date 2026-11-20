package com.elsaidi.TalebSaidi.teacherspace.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TeacherStaffDomainTest {

    @Test
    @DisplayName("Successfully create teacher staff with active status")
    void createStaff_success() {
        UUID teacherId = UUID.randomUUID();
        UUID staffUserId = UUID.randomUUID();

        TeacherStaff staff = TeacherStaff.create(teacherId, staffUserId);

        assertThat(staff.getTeacherId()).isEqualTo(teacherId);
        assertThat(staff.getStaffUserId()).isEqualTo(staffUserId);
        assertThat(staff.getStatus()).isEqualTo(StaffStatus.ACTIVE);
        assertThat(staff.isActive()).isTrue();
        assertThat(staff.getCreatedAt()).isNotNull();
    }

    @Test
    @DisplayName("Teacher cannot be added as their own assistant")
    void createStaff_selfAssignment_throwsValidationFailed() {
        UUID sameId = UUID.randomUUID();

        assertThatThrownBy(() -> TeacherStaff.create(sameId, sameId))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("Null teacherId or staffUserId throws NullPointerException")
    void createStaff_nullParameters_throwsNPE() {
        UUID validId = UUID.randomUUID();

        assertThatThrownBy(() -> TeacherStaff.create(null, validId))
                .isInstanceOf(NullPointerException.class);

        assertThatThrownBy(() -> TeacherStaff.create(validId, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("Disable and enable membership transitions")
    void membershipTransitions_success() {
        UUID teacherId = UUID.randomUUID();
        UUID staffUserId = UUID.randomUUID();

        TeacherStaff staff = TeacherStaff.create(teacherId, staffUserId);
        assertThat(staff.isActive()).isTrue();

        staff.disable();
        assertThat(staff.getStatus()).isEqualTo(StaffStatus.SUSPENDED);
        assertThat(staff.isActive()).isFalse();

        staff.enable();
        assertThat(staff.getStatus()).isEqualTo(StaffStatus.ACTIVE);
        assertThat(staff.isActive()).isTrue();
    }
}
