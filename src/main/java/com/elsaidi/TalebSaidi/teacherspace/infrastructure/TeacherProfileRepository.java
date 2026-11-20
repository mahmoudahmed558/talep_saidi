package com.elsaidi.TalebSaidi.teacherspace.infrastructure;

import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface TeacherProfileRepository extends JpaRepository<TeacherProfile, UUID> {

    Optional<TeacherProfile> findBySlug(String slug);

    boolean existsBySlug(String slug);

    boolean existsByUserId(UUID userId);
}
