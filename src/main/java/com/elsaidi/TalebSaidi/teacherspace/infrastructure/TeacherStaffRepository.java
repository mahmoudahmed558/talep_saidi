package com.elsaidi.TalebSaidi.teacherspace.infrastructure;

import com.elsaidi.TalebSaidi.teacherspace.domain.StaffStatus;
import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherStaff;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface TeacherStaffRepository extends JpaRepository<TeacherStaff, UUID> {

    Optional<TeacherStaff> findByStaffUserId(UUID staffUserId);

    boolean existsByStaffUserId(UUID staffUserId);

    List<TeacherStaff> findAllByTeacherId(UUID teacherId);

    Optional<TeacherStaff> findByTeacherIdAndStaffUserId(UUID teacherId, UUID staffUserId);

    long countByTeacherId(UUID teacherId);

    long countByTeacherIdAndStatus(UUID teacherId, StaffStatus status);
}
