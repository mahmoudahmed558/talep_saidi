package com.elsaidi.TalebSaidi.teacherspace.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.PermissionBundle;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StaffPermissionCatalogDomainTest {

    @Test
    @DisplayName("Catalog defines exactly the 7 canonical assistant permission keys from specification")
    void catalog_hasExactlySevenCanonicalKeys() {
        assertThat(StaffPermission.values()).containsExactlyInAnyOrder(
                StaffPermission.CONTENT_WRITE,
                StaffPermission.VIDEO_UPLOAD,
                StaffPermission.QUESTION_WRITE,
                StaffPermission.EXAM_DRAFT,
                StaffPermission.ESSAY_GRADE,
                StaffPermission.STUDENTS_VIEW,
                StaffPermission.REPORTS_VIEW
        );

        for (StaffPermission perm : StaffPermission.values()) {
            assertThat(perm.getArabicTitle()).isNotBlank();
            assertThat(perm.getDescription()).isNotBlank();
            assertThat(perm.getCategory()).isNotBlank();
            assertThat(StaffPermission.fromKey(perm.name())).isEqualTo(perm);
            assertThat(StaffPermission.fromKey("  " + perm.name().toLowerCase() + "  ")).isEqualTo(perm);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "PUBLISH", "CONTENT_PUBLISH", "APPROVE", "DELETE", "RELEASE_RESULTS", "CODE_GENERATE", "CONTENT_WRIT"})
    @DisplayName("Disallowed publish/delete or misspelled keys fail closed with INVALID_PERMISSION_KEY")
    void fromKey_invalidOrDisallowedKeys_failClosed(String invalidKey) {
        assertThatThrownBy(() -> StaffPermission.fromKey(invalidKey))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_PERMISSION_KEY);
    }

    @Test
    @DisplayName("Optional bundles map to the exact canonical permission sets and are immutable")
    void bundles_containExactCanonicalPermissions() {
        assertThat(PermissionBundle.CONTENT.getPermissions()).containsExactlyInAnyOrder(
                StaffPermission.CONTENT_WRITE,
                StaffPermission.VIDEO_UPLOAD
        );
        assertThat(PermissionBundle.EXAM.getPermissions()).containsExactlyInAnyOrder(
                StaffPermission.QUESTION_WRITE,
                StaffPermission.EXAM_DRAFT
        );
        assertThat(PermissionBundle.GRADING.getPermissions()).containsExactlyInAnyOrder(
                StaffPermission.ESSAY_GRADE,
                StaffPermission.STUDENTS_VIEW
        );
        assertThat(PermissionBundle.FULL.getPermissions()).containsExactlyInAnyOrder(StaffPermission.values());

        assertThatThrownBy(() -> PermissionBundle.CONTENT.getPermissions().add(StaffPermission.ESSAY_GRADE))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("StaffPermissionGrant composite ID enforces equality and non-null invariants")
    void staffPermissionGrant_invariants() {
        UUID staffId = UUID.randomUUID();
        StaffPermissionGrant grant1 = StaffPermissionGrant.of(staffId, StaffPermission.CONTENT_WRITE);
        StaffPermissionGrant grant2 = StaffPermissionGrant.of(staffId, StaffPermission.CONTENT_WRITE);

        assertThat(grant1.getStaffId()).isEqualTo(staffId);
        assertThat(grant1.getPermission()).isEqualTo(StaffPermission.CONTENT_WRITE);
        assertThat(grant1.getId()).isEqualTo(grant2.getId());
        assertThat(grant1.getId().hashCode()).isEqualTo(grant2.getId().hashCode());

        assertThatThrownBy(() -> StaffPermissionGrant.of(null, StaffPermission.CONTENT_WRITE))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> StaffPermissionGrant.of(staffId, null))
                .isInstanceOf(NullPointerException.class);
    }
}
