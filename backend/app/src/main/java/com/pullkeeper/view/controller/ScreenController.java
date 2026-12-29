package com.pullkeeper.view.controller;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.security.CurrentUser;
import com.pullkeeper.common.response.ApiResponse;
import com.pullkeeper.view.dto.ScreenDetailResponse;
import com.pullkeeper.view.dto.ScreenListResponse;
import com.pullkeeper.view.service.ScreenCaptureService;
import com.pullkeeper.view.service.ScreenDetailService;
import com.pullkeeper.view.service.ScreenListService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.file.Path;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "화면 지도")
@RestController
@RequiredArgsConstructor
public class ScreenController {

	private final ScreenListService screenListService;
	private final ScreenDetailService screenDetailService;
	private final ScreenCaptureService screenCaptureService;

	@Operation(summary = "VIEW-002 화면 지도에 그릴 화면 목록")
	@GetMapping("/crawl-runs/{runId}/screens")
	public ApiResponse<ScreenListResponse> list(@CurrentUser User me, @PathVariable Long runId) {
		return ApiResponse.ok(screenListService.list(runId, me.getId()));
	}

	@Operation(summary = "VIEW-004 화면 하나의 상세와 부르는 API")
	@GetMapping("/screens/{screenId}")
	public ApiResponse<ScreenDetailResponse> get(@CurrentUser User me, @PathVariable Long screenId) {
		return ApiResponse.ok(screenDetailService.get(screenId, me.getId()));
	}

	@Operation(summary = "VIEW-005 역할별 캡처 이미지", description = "size는 thumb(작은 사진, 기본값) 또는 full(원래 크기)")
	@GetMapping("/screens/{screenId}/captures/{roleId}")
	public ResponseEntity<Resource> capture(@CurrentUser User me, @PathVariable Long screenId, @PathVariable Long roleId,
			@RequestParam(defaultValue = "thumb") String size) {
		Path file = screenCaptureService.find(screenId, roleId, size, me.getId());
		return ResponseEntity.ok()
				.contentType(file.toString().endsWith(".png") ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG)
				.cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePrivate())
				.body(new FileSystemResource(file));
	}
}
