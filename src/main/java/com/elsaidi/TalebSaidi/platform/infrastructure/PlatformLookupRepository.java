package com.elsaidi.TalebSaidi.platform.infrastructure;

import com.elsaidi.TalebSaidi.platform.domain.LookupCategory;
import com.elsaidi.TalebSaidi.platform.domain.PlatformLookup;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for platform lookup entities (ADM-002).
 */
@Repository
public interface PlatformLookupRepository extends JpaRepository<PlatformLookup, Long> {

    List<PlatformLookup> findByCategoryAndActiveOrderBySortOrderAscNameArAsc(LookupCategory category, boolean active);

    List<PlatformLookup> findByActiveOrderByCategoryAscSortOrderAscNameArAsc(boolean active);

    List<PlatformLookup> findByCategoryOrderBySortOrderAscNameArAsc(LookupCategory category);

    Optional<PlatformLookup> findByCategoryAndCode(LookupCategory category, String code);

    boolean existsByCategoryAndCode(LookupCategory category, String code);
}
