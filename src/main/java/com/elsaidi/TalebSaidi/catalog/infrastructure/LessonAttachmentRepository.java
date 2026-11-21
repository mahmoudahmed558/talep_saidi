package com.elsaidi.TalebSaidi.catalog.infrastructure;

import com.elsaidi.TalebSaidi.catalog.domain.LessonAttachment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface LessonAttachmentRepository extends JpaRepository<LessonAttachment, UUID> {

    List<LessonAttachment> findAllByLessonIdOrderByCreatedAtAsc(UUID lessonId);

    List<LessonAttachment> findAllByLessonIdInOrderByCreatedAtAsc(Collection<UUID> lessonIds);

    Optional<LessonAttachment> findByIdAndLessonId(UUID id, UUID lessonId);
}
