package com.pullkeeper.project.controller;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.security.CurrentUser;
import com.pullkeeper.common.response.ApiResponse;
import com.pullkeeper.project.dto.ProjectCreateRequest;
import com.pullkeeper.project.dto.ProjectIdResponse;
import com.pullkeeper.project.dto.ProjectListResponse;
import com.pullkeeper.project.dto.ProjectResponse;
import com.pullkeeper.project.dto.ProjectUpdateRequest;
import com.pullkeeper.project.service.ProjectService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 컨트롤러는 요청을 받아 서비스에 넘기고 응답으로 감싸기만 한다. 업무 규칙은 서비스에 쓴다 */
@Tag(name = "프로젝트")
@RestController
@RequestMapping("/projects")
@RequiredArgsConstructor
public class ProjectController {

	private final ProjectService projectService;

	@Operation(summary = "PROJ-001 프로젝트 만들기")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public ApiResponse<ProjectIdResponse> create(@CurrentUser User me, @Valid @RequestBody ProjectCreateRequest request) {
		return ApiResponse.ok(projectService.create(request, me.getId()));
	}

	@Operation(summary = "PROJ-002 프로젝트 목록 보기")
	@GetMapping
	public ApiResponse<ProjectListResponse> list(@CurrentUser User me) {
		return ApiResponse.ok(projectService.list(me.getId()));
	}

	@Operation(summary = "PROJ-003 프로젝트 하나 보기")
	@GetMapping("/{projectId}")
	public ApiResponse<ProjectResponse> get(@CurrentUser User me, @PathVariable Long projectId) {
		return ApiResponse.ok(projectService.get(projectId, me.getId()));
	}

	@Operation(summary = "PROJ-004 프로젝트 고치기")
	@PatchMapping("/{projectId}")
	public ApiResponse<ProjectIdResponse> update(@CurrentUser User me, @PathVariable Long projectId,
			@Valid @RequestBody ProjectUpdateRequest request) {
		return ApiResponse.ok(projectService.update(projectId, request, me.getId()));
	}
}
