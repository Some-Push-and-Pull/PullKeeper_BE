package com.pullkeeper.view.controller;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.security.CurrentUser;
import com.pullkeeper.common.response.ApiResponse;
import com.pullkeeper.view.dto.ScreenEdgeListResponse;
import com.pullkeeper.view.service.ScreenEdgeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "화면 지도")
@RestController
@RequiredArgsConstructor
public class ScreenEdgeController {

	private final ScreenEdgeService screenEdgeService;

	@Operation(summary = "VIEW-003 화면 이동 선", description = "메뉴 이동과 리다이렉트도 표시를 붙여 함께 전달")
	@GetMapping("/crawl-runs/{runId}/screen-edges")
	public ApiResponse<ScreenEdgeListResponse> list(@CurrentUser User me, @PathVariable Long runId) {
		return ApiResponse.ok(screenEdgeService.list(runId, me.getId()));
	}
}
