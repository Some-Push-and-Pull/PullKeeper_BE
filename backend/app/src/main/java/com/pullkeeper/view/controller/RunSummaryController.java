package com.pullkeeper.view.controller;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.security.CurrentUser;
import com.pullkeeper.common.response.ApiResponse;
import com.pullkeeper.view.dto.RunSummaryResponse;
import com.pullkeeper.view.service.RunSummaryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "화면 지도")
@RestController
@RequiredArgsConstructor
public class RunSummaryController {

	private final RunSummaryService runSummaryService;

	@Operation(summary = "VIEW-001 상단 요약과 역할별 호출 가능 API 수")
	@GetMapping("/crawl-runs/{runId}/summary")
	public ApiResponse<RunSummaryResponse> get(@CurrentUser User me, @PathVariable Long runId) {
		return ApiResponse.ok(runSummaryService.get(runId, me.getId()));
	}
}
