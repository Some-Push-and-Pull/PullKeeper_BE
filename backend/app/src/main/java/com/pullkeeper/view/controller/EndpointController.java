package com.pullkeeper.view.controller;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.security.CurrentUser;
import com.pullkeeper.common.response.ApiResponse;
import com.pullkeeper.view.dto.EndpointListResponse;
import com.pullkeeper.view.service.EndpointListService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "API 보기")
@RestController
@RequiredArgsConstructor
public class EndpointController {

	private final EndpointListService endpointListService;

	@Operation(summary = "VIEW-007 API 목록과 역할별 호출 가능 여부")
	@GetMapping("/crawl-runs/{runId}/endpoints")
	public ApiResponse<EndpointListResponse> list(@CurrentUser User me, @PathVariable Long runId) {
		return ApiResponse.ok(endpointListService.list(runId, me.getId()));
	}
}
