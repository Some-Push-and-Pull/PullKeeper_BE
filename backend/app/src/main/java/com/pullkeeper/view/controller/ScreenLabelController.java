package com.pullkeeper.view.controller;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.security.CurrentUser;
import com.pullkeeper.common.response.ApiResponse;
import com.pullkeeper.view.dto.ScreenLabelRequest;
import com.pullkeeper.view.dto.ScreenLabelResponse;
import com.pullkeeper.view.service.ScreenLabelService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "화면 지도")
@RestController
@RequiredArgsConstructor
public class ScreenLabelController {

	private final ScreenLabelService screenLabelService;

	@Operation(summary = "VIEW-006 화면 이름 붙이기와 지우기")
	@PutMapping("/projects/{projectId}/screen-labels")
	public ApiResponse<ScreenLabelResponse> save(@CurrentUser User me, @PathVariable Long projectId,
			@Valid @RequestBody ScreenLabelRequest request) {
		return ApiResponse.ok(screenLabelService.save(projectId, request, me.getId()));
	}
}
