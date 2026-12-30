package com.pullkeeper.view.dto;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.springframework.web.util.UriUtils;

/** 내려받는 파일. JSON 응답이 아니라 내용을 그대로 줌 */
public record ExportFile(String name, byte[] content) {

	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm");

	/** 예: PushMe 진단_Postman_20261228_1000.json. 시각은 구조 파악을 시작한 한국 시각 */
	public static String name(String projectName, String kind, LocalDateTime startedAt, String extension) {
		String time = startedAt.atZone(ZoneId.systemDefault()).withZoneSameInstant(ZoneId.of("Asia/Seoul")).format(TIME);
		return (projectName + "_" + kind + "_" + time + "." + extension).replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
	}

	/** 한글 이름이 깨지지 않도록 filename*로 인코딩 */
	public String contentDisposition() {
		return "attachment; filename*=UTF-8''" + UriUtils.encode(name, StandardCharsets.UTF_8);
	}
}
