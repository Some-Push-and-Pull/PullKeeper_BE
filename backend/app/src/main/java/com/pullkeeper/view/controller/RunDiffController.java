package com.pullkeeper.view.controller;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.security.CurrentUser;
import com.pullkeeper.common.response.ApiResponse;
import com.pullkeeper.view.dto.RunDiffResponse;
import com.pullkeeper.view.service.RunDiffService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "내보내기")
@RestController
@RequiredArgsConstructor
public class RunDiffController {

	private final RunDiffService runDiffService;

	@Operation(summary = "VIEW-013 이전 실행과 달라진 화면과 API",
			description = "앞 실행이 없으면 baseRunId가 null, 대상 URL이 바뀌었으면 isTargetChanged가 true이고 목록은 모두 빈 배열")
	@GetMapping("/crawl-runs/{runId}/diff")
	public ApiResponse<RunDiffResponse> get(@CurrentUser User me, @PathVariable Long runId) {
		return ApiResponse.ok(runDiffService.get(runId, me.getId()));
	}
}
