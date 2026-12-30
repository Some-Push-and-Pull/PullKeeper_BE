package com.pullkeeper.project.repository;

import com.pullkeeper.project.entity.TargetRole;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TargetRoleRepository extends JpaRepository<TargetRole, Long> {

	/** 숨긴 역할까지 모두 */
	List<TargetRole> findByProjectId(Long projectId);

	List<TargetRole> findByProjectIdAndHiddenAtIsNullOrderById(Long projectId);

	/** 숨긴 역할도 포함 */
	boolean existsByIdAndProjectId(Long id, Long projectId);
}
