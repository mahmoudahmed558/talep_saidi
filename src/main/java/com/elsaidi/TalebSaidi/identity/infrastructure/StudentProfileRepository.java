package com.elsaidi.TalebSaidi.identity.infrastructure;

import com.elsaidi.TalebSaidi.identity.domain.StudentProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface StudentProfileRepository extends JpaRepository<StudentProfile, UUID> {
}
