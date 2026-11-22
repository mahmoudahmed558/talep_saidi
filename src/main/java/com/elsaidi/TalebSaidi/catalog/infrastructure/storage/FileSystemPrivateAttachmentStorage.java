package com.elsaidi.TalebSaidi.catalog.infrastructure.storage;

import com.elsaidi.TalebSaidi.catalog.application.PrivateAttachmentStorage;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Filesystem-backed private attachment storage with memory cache fallback (MED-008, ص 19, 90-93).
 * Enforces path traversal protection and private directory isolation (never public).
 */
@Slf4j
@Component
public class FileSystemPrivateAttachmentStorage implements PrivateAttachmentStorage {

    private final AppProperties appProperties;
    private final Map<String, byte[]> memoryStore = new ConcurrentHashMap<>();

    public FileSystemPrivateAttachmentStorage(AppProperties appProperties) {
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties must not be null");
    }

    @Override
    public void store(String fileKey, byte[] data, String contentType) {
        String sanitizedKey = sanitizeKey(fileKey);
        byte[] copy = data != null ? data.clone() : new byte[0];
        memoryStore.put(sanitizedKey, copy);

        try {
            Path targetPath = resolvePath(sanitizedKey);
            Path parent = targetPath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.write(targetPath, copy, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (Exception ex) {
            log.warn("Could not write attachment to disk for key '{}', kept in memory fallback: {}", sanitizedKey, ex.getMessage());
        }
    }

    @Override
    public byte[] load(String fileKey) {
        String sanitizedKey = sanitizeKey(fileKey);
        if (memoryStore.containsKey(sanitizedKey)) {
            return memoryStore.get(sanitizedKey).clone();
        }

        try {
            Path targetPath = resolvePath(sanitizedKey);
            if (Files.exists(targetPath)) {
                byte[] data = Files.readAllBytes(targetPath);
                memoryStore.put(sanitizedKey, data.clone());
                return data;
            }
        } catch (IOException ex) {
            log.error("Failed to read private attachment from disk for key '{}': {}", sanitizedKey, ex.getMessage());
        }
        return null;
    }

    @Override
    public boolean exists(String fileKey) {
        String sanitizedKey = sanitizeKey(fileKey);
        if (memoryStore.containsKey(sanitizedKey)) {
            return true;
        }
        try {
            Path targetPath = resolvePath(sanitizedKey);
            return Files.exists(targetPath);
        } catch (Exception ex) {
            return false;
        }
    }

    private String sanitizeKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Attachment fileKey must not be blank");
        }
        if (rawKey.contains("..") || rawKey.contains("\\")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Attachment fileKey cannot contain path traversal sequences");
        }
        return rawKey.trim();
    }

    private Path resolvePath(String sanitizedKey) {
        String basePathStr = appProperties.getAttachment().getStoragePath();
        Path basePath = Paths.get(basePathStr).toAbsolutePath().normalize();
        Path resolved = basePath.resolve(sanitizedKey).normalize();
        if (!resolved.startsWith(basePath)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Attachment path escapes private storage boundary");
        }
        return resolved;
    }
}
