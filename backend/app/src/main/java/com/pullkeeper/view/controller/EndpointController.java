package com.pullkeeper.view.controller;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.security.CurrentUser;
import com.pullkeeper.common.response.ApiResponse;
import com.pullkeeper.view.dto.EndpointComparisonResponse;
import com.pullkeeper.view.dto.EndpointDetailResponse;
import com.pullkeeper.view.dto.EndpointListResponse;
import com.pullkeeper.view.service.EndpointComparisonService;
import com.pullkeeper.view.service.EndpointDetailService;
import com.pullkeeper.view.service.EndpointListService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "API 보기")
@RestController
@RequiredArgsConstructor
public class EndpointController {

	private final EndpointListService endpointListService;
	private final EndpointDetailService endpointDetailService;
	private final EndpointComparisonService endpointComparisonService;

	@Operation(summary = "VIEW-007 API 목록과 역할별 호출 가능 여부")
	@GetMapping("/crawl-runs/{runId}/endpoints")
	public ApiResponse<EndpointListResponse> list(@CurrentUser User me, @PathVariable Long runId) {
		return ApiResponse.ok(endpointListService.list(runId, me.getId()));
	}

	@Operation(summary = "VIEW-008 API 하나의 파라미터, 요청, 응답", description = "roleId는 지금 고른 역할. 그 역할로 보낸 요청만 나옴")
	@GetMapping("/endpoints/{endpointId}")
	public ApiResponse<EndpointDetailResponse> get(@CurrentUser User me, @PathVariable Long endpointId,
			@RequestParam Long roleId) {
		return ApiResponse.ok(endpointDetailService.get(endpointId, roleId, me.getId()));
	}

	@Operation(summary = "VIEW-009 본인과 타인 데이터로 부른 결과 비교", description = "대상 웹에 요청을 새로 보내지 않고 구조 파악 때 받은 응답만 사용")
	@GetMapping("/endpoints/{endpointId}/comparisons")
	public ApiResponse<EndpointComparisonResponse> compare(@CurrentUser User me, @PathVariable Long endpointId,
			@RequestParam Long roleId) {
		return ApiResponse.ok(endpointComparisonService.get(endpointId, roleId, me.getId()));
	}
}
