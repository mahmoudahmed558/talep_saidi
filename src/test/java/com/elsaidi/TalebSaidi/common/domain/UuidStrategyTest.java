package com.elsaidi.TalebSaidi.common.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.id.uuid.UuidVersion7Strategy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class UuidStrategyTest {

    @Test
    @DisplayName("BaseEntity id field must use RFC 9562 UUIDv7 generator and immutable non-null column")
    void baseEntityId_shouldUseUuidV7Generator() throws NoSuchFieldException {
        Field idField = BaseEntity.class.getDeclaredField("id");

        assertThat(idField.getType()).isEqualTo(UUID.class);
        assertThat(idField.isAnnotationPresent(Id.class)).isTrue();

        UuidGenerator generator = idField.getAnnotation(UuidGenerator.class);
        assertThat(generator).isNotNull();
        assertThat(generator.style()).isEqualTo(UuidGenerator.Style.VERSION_7);

        Column column = idField.getAnnotation(Column.class);
        assertThat(column).isNotNull();
        assertThat(column.name()).isEqualTo("id");
        assertThat(column.nullable()).isFalse();
        assertThat(column.updatable()).isFalse();
    }

    @Test
    @DisplayName("BaseEntity version field must enforce optimistic locking starting at 0")
    void baseEntityVersion_shouldEnforceOptimisticLocking() throws NoSuchFieldException {
        Field versionField = BaseEntity.class.getDeclaredField("version");

        assertThat(versionField.isAnnotationPresent(Version.class)).isTrue();
        Column column = versionField.getAnnotation(Column.class);
        assertThat(column).isNotNull();
        assertThat(column.nullable()).isFalse();

        BaseEntity sample = new BaseEntity() {};
        assertThat(sample.getVersion()).isEqualTo(0L);
    }

    @Test
    @DisplayName("Hibernate UuidVersion7Strategy must generate RFC 9562 v7 monotonic collision-free UUIDs")
    void uuidV7Strategy_shouldGenerateTimeOrderedUniqueVersion7Uuids() {
        UuidVersion7Strategy strategy = UuidVersion7Strategy.INSTANCE;
        int count = 5_000;
        Set<UUID> generated = new HashSet<>(count);

        long previousTimestamp = -1L;
        UUID previousUuid = null;

        for (int i = 0; i < count; i++) {
            UUID current = strategy.generateUuid(null);

            assertThat(current.version()).isEqualTo(7);
            assertThat(current.variant()).isEqualTo(2);
            assertThat(generated.add(current)).isTrue();

            long currentTimestamp = current.getMostSignificantBits() >>> 16;
            assertThat(currentTimestamp).isGreaterThanOrEqualTo(previousTimestamp);

            if (previousUuid != null) {
                assertThat(current.toString().compareTo(previousUuid.toString()))
                        .as("UUIDv7 string representation must be monotonically increasing for B-Tree locality")
                        .isGreaterThan(0);
            }

            previousTimestamp = currentTimestamp;
            previousUuid = current;
        }

        assertThat(generated).hasSize(count);
    }
}
