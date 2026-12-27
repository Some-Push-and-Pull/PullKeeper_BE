package com.pullkeeper.crawl.controller;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.security.CurrentUser;
import com.pullkeeper.common.response.ApiResponse;
import com.pullkeeper.crawl.dto.CrawlRunListResponse;
import com.pullkeeper.crawl.dto.CrawlRunResponse;
import com.pullkeeper.crawl.dto.CrawlStartRequest;
import com.pullkeeper.crawl.dto.CrawlStartResponse;
import com.pullkeeper.crawl.service.CrawlRunService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 실행 취소(CRAWL-004)는 12/31 몫이 아니라 아직 없다 */
@Tag(name = "구조 파악")
@RestController
@RequiredArgsConstructor
public class CrawlRunController {

	private final CrawlRunService crawlRunService;

	@Operation(summary = "CRAWL-001 구조 파악 시작")
	@PostMapping("/projects/{projectId}/crawl-runs")
	@ResponseStatus(HttpStatus.CREATED)
	public ApiResponse<CrawlStartResponse> start(@CurrentUser User me, @PathVariable Long projectId,
			@RequestBody CrawlStartRequest request) {
		return ApiResponse.ok(crawlRunService.start(projectId, request, me.getId()));
	}

	@Operation(summary = "CRAWL-002 실행 기록 목록 보기")
	@GetMapping("/projects/{projectId}/crawl-runs")
	public ApiResponse<CrawlRunListResponse> list(@CurrentUser User me, @PathVariable Long projectId) {
		return ApiResponse.ok(crawlRunService.list(projectId, me));
	}

	@Operation(summary = "CRAWL-003 실행 상태와 진행 상황 보기")
	@GetMapping("/crawl-runs/{runId}")
	public ApiResponse<CrawlRunResponse> get(@CurrentUser User me, @PathVariable Long runId) {
		return ApiResponse.ok(crawlRunService.get(runId, me.getId()));
	}
}
