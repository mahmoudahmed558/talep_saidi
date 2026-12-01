package com.elsaidi.TalebSaidi.platform.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.platform.api.CreateLookupRequest;
import com.elsaidi.TalebSaidi.platform.api.PlatformLookupView;
import com.elsaidi.TalebSaidi.platform.api.PlatformSettingView;
import com.elsaidi.TalebSaidi.platform.api.PublicConfigView;
import com.elsaidi.TalebSaidi.platform.api.UpdateLookupRequest;
import com.elsaidi.TalebSaidi.platform.api.UpdateSettingRequest;
import com.elsaidi.TalebSaidi.platform.domain.LookupCategory;
import com.elsaidi.TalebSaidi.platform.domain.PlatformLookup;
import com.elsaidi.TalebSaidi.platform.domain.PlatformSetting;
import com.elsaidi.TalebSaidi.platform.infrastructure.PlatformLookupRepository;
import com.elsaidi.TalebSaidi.platform.infrastructure.PlatformSettingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Application service for managing centralized platform settings, policies, and reference lookup tables (ADM-002).
 * Integrates high-performance caching and automatic cache invalidation on administrative mutations.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PlatformSettingsService {

    private final PlatformLookupRepository lookupRepository;
    private final PlatformSettingRepository settingRepository;
    private final AuditTrailPublisher auditTrailPublisher;
    private final org.springframework.jdbc.core.simple.JdbcClient jdbcClient;

    @Transactional(readOnly = true)
    @Cacheable(value = "platform_settings", key = "'public_config'")
    public PublicConfigView getPublicConfig() {
        log.debug("Cache miss: loading public platform configuration from database");
        List<PlatformSetting> publicSettings = settingRepository.findByIsPublicTrue();

        Map<String, String> settingsMap = new HashMap<>();
        boolean maintenanceMode = false;
        String announcementText = "";
        int maxFileUploadMb = 25;

        for (PlatformSetting s : publicSettings) {
            settingsMap.put(s.getKey(), s.getValue());
            if ("system.maintenance_mode".equalsIgnoreCase(s.getKey())) {
                maintenanceMode = Boolean.parseBoolean(s.getValue());
            } else if ("system.announcement_text".equalsIgnoreCase(s.getKey())) {
                announcementText = s.getValue();
            } else if ("system.max_file_upload_mb".equalsIgnoreCase(s.getKey())) {
                try {
                    maxFileUploadMb = Integer.parseInt(s.getValue());
                } catch (NumberFormatException ignored) {
                }
            }
        }

        return new PublicConfigView(maintenanceMode, announcementText, maxFileUploadMb, settingsMap);
    }

    @Transactional(readOnly = true)
    @Cacheable(value = "platform_lookups", key = "#category.name() + ':' + #activeOnly")
    public List<PlatformLookupView> getLookups(LookupCategory category, boolean activeOnly) {
        log.debug("Cache miss: loading lookups for category={} activeOnly={}", category, activeOnly);
        List<PlatformLookup> lookups = activeOnly
                ? lookupRepository.findByCategoryAndActiveOrderBySortOrderAscNameArAsc(category, true)
                : lookupRepository.findByCategoryOrderBySortOrderAscNameArAsc(category);
        return lookups.stream().map(PlatformLookupView::from).toList();
    }

    @Transactional(readOnly = true)
    @Cacheable(value = "platform_lookups", key = "'all_grouped'")
    public Map<String, List<PlatformLookupView>> getAllActiveLookupsGrouped() {
        log.debug("Cache miss: loading all active lookups grouped by category");
        List<PlatformLookup> all = lookupRepository.findByActiveOrderByCategoryAscSortOrderAscNameArAsc(true);
        Map<String, List<PlatformLookupView>> grouped = new LinkedHashMap<>();

        for (LookupCategory cat : LookupCategory.values()) {
            grouped.put(cat.name(), all.stream()
                    .filter(l -> l.getCategory() == cat)
                    .map(PlatformLookupView::from)
                    .toList());
        }
        return grouped;
    }

    @Transactional(readOnly = true)
    public List<PlatformSettingView> getAllSettings() {
        return settingRepository.findAll().stream()
                .map(PlatformSettingView::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public PlatformSettingView getSetting(String key) {
        PlatformSetting setting = settingRepository.findById(key)
                .orElseThrow(() -> new BusinessException(ErrorCode.SETTING_NOT_FOUND, "Setting with key '" + key + "' was not found"));
        return PlatformSettingView.from(setting);
    }

    @Transactional
    @CacheEvict(value = "platform_settings", allEntries = true)
    public PlatformSettingView updateSetting(String key, UpdateSettingRequest request, AuthenticatedUser actor) {
        PlatformSetting setting = settingRepository.findById(key)
                .orElseThrow(() -> new BusinessException(ErrorCode.SETTING_NOT_FOUND, "Setting with key '" + key + "' was not found"));

        if (request.expectedVersion() != null && setting.getVersion() != request.expectedVersion()) {
            throw new BusinessException(ErrorCode.CONCURRENCY_CONFLICT,
                    "Setting version conflict: expected " + request.expectedVersion() + " but found " + setting.getVersion());
        }

        String oldValue = setting.getValue();
        setting.updateValue(request.value(), actor.userId());
        PlatformSetting saved = settingRepository.saveAndFlush(setting);

        Map<String, Object> meta = new HashMap<>();
        meta.put("key", key);
        meta.put("oldValue", oldValue);
        meta.put("newValue", request.value());
        meta.put("category", setting.getCategory().name());
        meta.put("reason", request.reason() != null && !request.reason().isBlank() ? request.reason() : "N/A");

        auditTrailPublisher.publishAs(actor.userId(), actor.role(), "PLATFORM_SETTING_UPDATED", "PLATFORM_SETTING", key, meta);
        log.info("Platform setting updated by actorId={}: key={} oldValue='{}' newValue='{}'",
                actor.userId(), key, oldValue, request.value());

        return PlatformSettingView.from(saved);
    }

    @Transactional(readOnly = true)
    public List<PlatformLookupView> getAllLookupsForAdmin(LookupCategory category) {
        List<PlatformLookup> lookups = category != null
                ? lookupRepository.findByCategoryOrderBySortOrderAscNameArAsc(category)
                : lookupRepository.findAll();
        return lookups.stream().map(PlatformLookupView::from).toList();
    }

    @Transactional(readOnly = true)
    public PlatformLookupView getLookupById(Long id) {
        PlatformLookup lookup = lookupRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.LOOKUP_NOT_FOUND, "Lookup with id " + id + " was not found"));
        return PlatformLookupView.from(lookup);
    }

    @Transactional
    @CacheEvict(value = "platform_lookups", allEntries = true)
    public PlatformLookupView createLookup(CreateLookupRequest request, AuthenticatedUser actor) {
        String normalizedCode = request.code().trim().toUpperCase();
        if (lookupRepository.existsByCategoryAndCode(request.category(), normalizedCode)) {
            throw new BusinessException(ErrorCode.LOOKUP_CODE_ALREADY_EXISTS,
                    "Lookup with code '" + normalizedCode + "' already exists in category " + request.category());
        }

        PlatformLookup lookup = PlatformLookup.create(
                request.category(),
                normalizedCode,
                request.nameAr(),
                request.nameEn(),
                request.sortOrder(),
                request.active(),
                request.metadata()
        );

        PlatformLookup saved = lookupRepository.save(lookup);

        Map<String, Object> meta = new HashMap<>();
        meta.put("category", saved.getCategory().name());
        meta.put("code", saved.getCode());
        meta.put("nameAr", saved.getNameAr());
        meta.put("sortOrder", saved.getSortOrder());

        auditTrailPublisher.publishAs(actor.userId(), actor.role(), "PLATFORM_LOOKUP_CREATED", "PLATFORM_LOOKUP", saved.getId().toString(), meta);
        log.info("Platform lookup created by actorId={}: id={} category={} code={}",
                actor.userId(), saved.getId(), saved.getCategory(), saved.getCode());

        return PlatformLookupView.from(saved);
    }

    @Transactional
    @CacheEvict(value = "platform_lookups", allEntries = true)
    public PlatformLookupView updateLookup(Long id, UpdateLookupRequest request, AuthenticatedUser actor) {
        PlatformLookup lookup = lookupRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.LOOKUP_NOT_FOUND, "Lookup with id " + id + " was not found"));

        lookup.update(
                request.nameAr(),
                request.nameEn(),
                request.sortOrder(),
                request.active(),
                request.metadata()
        );

        PlatformLookup saved = lookupRepository.save(lookup);

        Map<String, Object> meta = new HashMap<>();
        meta.put("category", saved.getCategory().name());
        meta.put("code", saved.getCode());
        meta.put("nameAr", saved.getNameAr());
        meta.put("active", saved.isActive());

        auditTrailPublisher.publishAs(actor.userId(), actor.role(), "PLATFORM_LOOKUP_UPDATED", "PLATFORM_LOOKUP", saved.getId().toString(), meta);
        log.info("Platform lookup updated by actorId={}: id={} code={} active={}",
                actor.userId(), saved.getId(), saved.getCode(), saved.isActive());

        return PlatformLookupView.from(saved);
    }

    @Transactional
    @CacheEvict(value = "platform_lookups", allEntries = true)
    public void deleteLookup(Long id, AuthenticatedUser actor) {
        PlatformLookup lookup = lookupRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.LOOKUP_NOT_FOUND, "Lookup with id " + id + " was not found"));

        long refCount = countActiveReferences(lookup);
        if (refCount > 0L) {
            throw new BusinessException(
                    ErrorCode.LOOKUP_IN_USE,
                    "Cannot delete lookup '" + lookup.getCode() + "' because it is referenced by "
                            + refCount + " active record(s); deactivate it instead");
        }

        lookupRepository.delete(lookup);

        Map<String, Object> meta = new HashMap<>();
        meta.put("category", lookup.getCategory().name());
        meta.put("code", lookup.getCode());
        meta.put("nameAr", lookup.getNameAr());

        auditTrailPublisher.publishAs(actor.userId(), actor.role(), "PLATFORM_LOOKUP_DELETED", "PLATFORM_LOOKUP", id.toString(), meta);
        log.info("Platform lookup deleted by actorId={}: id={} code={}", actor.userId(), id, lookup.getCode());
    }

    private long countActiveReferences(PlatformLookup lookup) {
        return switch (lookup.getCategory()) {
            case GRADE_LEVEL -> {
                long courses = queryCount("SELECT COUNT(*) FROM courses WHERE grade_level = :code", lookup.getCode(), null);
                long students = queryCount("SELECT COUNT(*) FROM student_profiles WHERE grade_level = :code", lookup.getCode(), null);
                yield courses + students;
            }
            case GOVERNORATE -> queryCount(
                    "SELECT COUNT(*) FROM student_profiles WHERE governorate = :code OR governorate = :nameAr",
                    lookup.getCode(), lookup.getNameAr());
            case SUBJECT -> {
                long teachers = queryCount(
                        "SELECT COUNT(*) FROM teacher_profiles WHERE subject = :code OR subject = :nameAr",
                        lookup.getCode(), lookup.getNameAr());
                long questions = queryCount(
                        "SELECT COUNT(*) FROM questions WHERE subject = :code OR subject = :nameAr",
                        lookup.getCode(), lookup.getNameAr());
                yield teachers + questions;
            }
            case OTHER -> 0L;
        };
    }

    private long queryCount(String sql, String code, String nameAr) {
        var spec = jdbcClient.sql(sql).param("code", code);
        if (nameAr != null) {
            spec = spec.param("nameAr", nameAr);
        }
        Long val = spec.query(Long.class).single();
        return val != null ? val : 0L;
    }
}
