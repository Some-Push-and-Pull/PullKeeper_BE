package com.pullkeeper.project.repository;

import com.pullkeeper.project.entity.TargetRole;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TargetRoleRepository extends JpaRepository<TargetRole, Long> {

	List<TargetRole> findByProjectIdAndHiddenAtIsNullOrderById(Long projectId);
}
