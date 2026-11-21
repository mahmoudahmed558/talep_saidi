package com.elsaidi.TalebSaidi.enrollment.infrastructure;

import com.elsaidi.TalebSaidi.enrollment.domain.ActivationCodeBatch;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface ActivationCodeBatchRepository extends JpaRepository<ActivationCodeBatch, UUID> {

    Page<ActivationCodeBatch> findAllByTeacherIdOrderByCreatedAtDesc(UUID teacherId, Pageable pageable);

    Page<ActivationCodeBatch> findAllByTeacherIdAndCourseIdOrderByCreatedAtDesc(UUID teacherId, UUID courseId, Pageable pageable);

    Optional<ActivationCodeBatch> findByIdAndTeacherId(UUID id, UUID teacherId);
}
