package com.pullkeeper.view.controller;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.security.CurrentUser;
import com.pullkeeper.view.dto.ExportFile;
import com.pullkeeper.view.service.EndpointExportService;
import com.pullkeeper.view.service.PostmanExportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "내보내기")
@RestController
@RequiredArgsConstructor
public class ExportController {

	private static final MediaType XLSX =
			MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

	private final EndpointExportService endpointExportService;
	private final PostmanExportService postmanExportService;

	@Operation(summary = "VIEW-011 API 목록 엑셀 파일 받기")
	@GetMapping("/crawl-runs/{runId}/exports/endpoints")
	public ResponseEntity<byte[]> endpoints(@CurrentUser User me, @PathVariable Long runId) {
		return download(endpointExportService.export(runId, me.getId()), XLSX);
	}

	@Operation(summary = "VIEW-012 Postman 파일 받기", description = "Postman에 바로 넣을 수 있게 data로 감싸지 않음")
	@GetMapping("/crawl-runs/{runId}/exports/postman")
	public ResponseEntity<byte[]> postman(@CurrentUser User me, @PathVariable Long runId) {
		return download(postmanExportService.export(runId, me.getId()), MediaType.APPLICATION_JSON);
	}

	private static ResponseEntity<byte[]> download(ExportFile file, MediaType type) {
		return ResponseEntity.ok().contentType(type)
				.header(HttpHeaders.CONTENT_DISPOSITION, file.contentDisposition()).body(file.content());
	}
}
