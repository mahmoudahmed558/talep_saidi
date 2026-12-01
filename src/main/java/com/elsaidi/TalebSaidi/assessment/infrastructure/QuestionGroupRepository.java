package com.elsaidi.TalebSaidi.assessment.infrastructure;

import com.elsaidi.TalebSaidi.assessment.domain.QuestionGroup;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface QuestionGroupRepository extends JpaRepository<QuestionGroup, UUID>, JpaSpecificationExecutor<QuestionGroup> {

    Optional<QuestionGroup> findByIdAndTeacherId(UUID id, UUID teacherId);

    List<QuestionGroup> findAllByTeacherIdAndIdIn(UUID teacherId, Collection<UUID> ids);
}
