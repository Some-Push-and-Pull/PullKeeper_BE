package com.pullkeeper.view.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** ExchangeSaver가 결과 폴더에 저장한 요청과 응답 본문 읽기 (4.4.3, 4.4.4) */
@Slf4j
@Component
class ExchangeBodies {

	/** 저장한 본문이 없으면 null. 파일이 지워졌어도 나머지 값은 볼 수 있게 null과 로그로 처리 */
	String read(String resultDir, String fileKey, Long exchangeId) {
		if (fileKey == null) {
			return null;
		}
		Path dir = Path.of(resultDir).normalize();
		Path file = dir.resolve(fileKey).normalize();
		if (!file.startsWith(dir)) {
			log.error("결과 폴더 밖의 본문 경로 exchangeId={}", exchangeId);
			return null;
		}
		try {
			// 잘린 글자가 있어도 실패하지 않도록 바이트로 읽어 변환
			return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
		} catch (IOException e) {
			log.warn("DB에는 있지만 읽을 수 없는 본문 exchangeId={} {}", exchangeId, e.getClass().getSimpleName());
			return null;
		}
	}
}
