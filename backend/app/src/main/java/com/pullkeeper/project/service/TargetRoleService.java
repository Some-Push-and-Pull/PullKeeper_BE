package com.pullkeeper.project.service;

import com.pullkeeper.project.dto.TargetRoleListResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 역할과 테스트 계정 보기 (2.2.1) */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class TargetRoleService {

	private final ProjectAccess projectAccess;
	private final TargetRoleReader roleReader;

	public TargetRoleListResponse list(Long projectId, Long userId) {
		projectAccess.requireOwned(projectId, userId);
		return TargetRoleListResponse.of(roleReader.activeRoles(projectId));
	}
}
