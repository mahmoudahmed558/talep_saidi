package com.elsaidi.TalebSaidi.assessment.infrastructure;

import com.elsaidi.TalebSaidi.assessment.domain.Question;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface QuestionRepository extends JpaRepository<Question, UUID>, JpaSpecificationExecutor<Question> {

    Optional<Question> findByIdAndTeacherId(UUID id, UUID teacherId);

    List<Question> findAllByTeacherIdAndStatusAndIdIn(UUID teacherId, QuestionStatus status, Collection<UUID> ids);

    List<Question> findAllByTeacherIdAndIdIn(UUID teacherId, Collection<UUID> ids);

    List<Question> findAllByTeacherIdAndGroupIdAndStatusOrderByCreatedAtAsc(
            UUID teacherId,
            UUID groupId,
            QuestionStatus status);

    @org.springframework.data.jpa.repository.Query("""
            SELECT q.groupId, COUNT(q)
            FROM Question q
            WHERE q.teacherId = :teacherId
              AND q.groupId IN :groupIds
              AND q.status = :status
            GROUP BY q.groupId
            """)
    List<Object[]> countGroupedByGroupIdAndStatus(
            @org.springframework.data.repository.query.Param("teacherId") UUID teacherId,
            @org.springframework.data.repository.query.Param("groupIds") Collection<UUID> groupIds,
            @org.springframework.data.repository.query.Param("status") QuestionStatus status);

    long countByTeacherIdAndGroupIdAndStatus(UUID teacherId, UUID groupId, QuestionStatus status);

    long countByTeacherIdAndStatus(UUID teacherId, QuestionStatus status);
}
