package com.pullkeeper.project.service;

import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.project.ProjectErrorCode;
import com.pullkeeper.project.entity.Project;
import com.pullkeeper.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 내가 만든 프로젝트인지 확인한다 (C.4 회원 확인). 모든 모듈이 이것을 쓴다.
 * 실행, 화면, API 번호를 받는 기능은 그 번호로 프로젝트를 먼저 찾은 뒤 부른다.
 */
@Component
@RequiredArgsConstructor
public class ProjectAccess {

	private final ProjectRepository projects;

	/** 없는 프로젝트와 남의 프로젝트를 똑같이 404로 답한다. 403이면 프로젝트가 있다는 것이 드러난다 */
	public Project requireOwned(Long projectId, Long userId) {
		return projects.findByIdAndCreatedBy(projectId, userId)
				.orElseThrow(() -> new BusinessException(ProjectErrorCode.PROJECT_NOT_FOUND, "projectId=" + projectId));
	}

	/** 같은 프로젝트에 동시에 들어온 요청을 차례로 처리해야 할 때 쓴다. @Transactional 안에서 부른다 */
	public Project requireOwnedForUpdate(Long projectId, Long userId) {
		return projects.findForUpdate(projectId, userId)
				.orElseThrow(() -> new BusinessException(ProjectErrorCode.PROJECT_NOT_FOUND, "projectId=" + projectId));
	}
}
