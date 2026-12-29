package com.pullkeeper.project.controller;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.security.CurrentUser;
import com.pullkeeper.common.response.ApiResponse;
import com.pullkeeper.project.dto.ProjectIdResponse;
import com.pullkeeper.project.dto.TargetRoleListResponse;
import com.pullkeeper.project.dto.TargetRoleSaveRequest;
import com.pullkeeper.project.service.TargetRoleSaveService;
import com.pullkeeper.project.service.TargetRoleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 대상 웹의 역할과 테스트 계정 */
@Tag(name = "역할과 계정")
@RestController
@RequestMapping("/projects/{projectId}/roles")
@RequiredArgsConstructor
public class TargetRoleController {

	private final TargetRoleService targetRoleService;
	private final TargetRoleSaveService targetRoleSaveService;

	@Operation(summary = "PROJ-007 역할과 테스트 계정 보기")
	@GetMapping
	public ApiResponse<TargetRoleListResponse> list(@CurrentUser User me, @PathVariable Long projectId) {
		return ApiResponse.ok(targetRoleService.list(projectId, me.getId()));
	}

	@Operation(summary = "PROJ-006 역할과 계정 한 번에 저장")
	@PutMapping
	public ApiResponse<ProjectIdResponse> save(@CurrentUser User me, @PathVariable Long projectId,
			@Valid @RequestBody TargetRoleSaveRequest request) {
		return ApiResponse.ok(targetRoleSaveService.save(projectId, request, me.getId()));
	}
}
