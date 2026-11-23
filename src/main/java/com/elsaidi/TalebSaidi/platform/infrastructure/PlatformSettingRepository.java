package com.elsaidi.TalebSaidi.platform.infrastructure;

import com.elsaidi.TalebSaidi.platform.domain.PlatformSetting;
import com.elsaidi.TalebSaidi.platform.domain.SettingCategory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Spring Data JPA repository for platform setting entities (ADM-002).
 */
@Repository
public interface PlatformSettingRepository extends JpaRepository<PlatformSetting, String> {

    List<PlatformSetting> findByCategory(SettingCategory category);

    List<PlatformSetting> findByIsPublicTrue();
}
