package com.elsaidi.TalebSaidi.teacherspace.application;

import com.elsaidi.TalebSaidi.common.api.PageResponse;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.teacherspace.api.PublicTeacherDirectoryItemView;
import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherProfile;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Application service serving public teacher directory browsing and lookup («أهل العلم»).
 */
@Service
@RequiredArgsConstructor
public class PublicTeacherDirectoryService {

    private final PublicTeacherDirectoryQueryRepository directoryQueryRepository;

    @Transactional(readOnly = true)
    public PageResponse<PublicTeacherDirectoryItemView> listPublicTeachers(
            String subject,
            String query,
            int page,
            int size) {
        int boundedPage = Math.max(0, page);
        int boundedSize = Math.max(1, Math.min(size, 100));
        Pageable pageable = PageRequest.of(boundedPage, boundedSize);

        Page<PublicTeacherDirectoryItemView> resultPage =
                directoryQueryRepository.searchActiveTeachers(subject, query, pageable);

        return PageResponse.<PublicTeacherDirectoryItemView>builder()
                .items(resultPage.getContent())
                .page(resultPage.getNumber())
                .size(resultPage.getSize())
                .totalElements(resultPage.getTotalElements())
                .totalPages(resultPage.getTotalPages())
                .first(resultPage.isFirst())
                .last(resultPage.isLast())
                .build();
    }

    @Transactional(readOnly = true)
    public PublicTeacherDirectoryItemView getPublicTeacherBySlug(String rawSlug) {
        String normalizedSlug = TeacherProfile.normalizeAndValidateSlug(rawSlug);
        return directoryQueryRepository.findActiveTeacherBySlug(normalizedSlug)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.TEACHER_NOT_FOUND,
                        "Teacher not found or space is inactive: " + normalizedSlug
                ));
    }
}
