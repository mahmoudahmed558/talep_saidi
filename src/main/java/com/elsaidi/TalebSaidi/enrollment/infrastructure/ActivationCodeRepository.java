package com.elsaidi.TalebSaidi.enrollment.infrastructure;

import com.elsaidi.TalebSaidi.enrollment.domain.ActivationCode;
import com.elsaidi.TalebSaidi.enrollment.domain.ActivationCodeStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ActivationCodeRepository extends JpaRepository<ActivationCode, Long> {

    Optional<ActivationCode> findByCodeHash(String codeHash);

    long countByBatchId(UUID batchId);

    long countByBatchIdAndStatus(UUID batchId, ActivationCodeStatus status);

    @Query("""
            SELECT c.batchId, c.status, COUNT(c)
            FROM ActivationCode c
            WHERE c.batchId IN :batchIds
            GROUP BY c.batchId, c.status
            """)
    List<Object[]> countGroupedByBatchIdAndStatus(@Param("batchIds") Collection<UUID> batchIds);
}
