package com.pullkeeper.view.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** 결과 폴더의 JSON 읽기. 파일이 없거나 형식이 다르면 예외를 던져 실행을 실패로 끝냄 */
@Component
@RequiredArgsConstructor
class EngineResultReader {

	private final JsonMapper json;

	EngineResult read(Path dir) {
		return new EngineResult(
				List.of(read(dir, "inventory.json", EngineResult.Api[].class)),
				List.of(read(dir, "03-crawls.json", EngineResult.Crawl[].class)),
				read(dir, "04-replay.json", EngineResult.Replay.class));
	}

	private <T> T read(Path dir, String name, Class<T> type) {
		try {
			return json.readValue(Files.readString(dir.resolve(name)), type);
		} catch (IOException | RuntimeException e) {
			throw new IllegalStateException("엔진 결과 파일을 읽을 수 없음: " + name, e);
		}
	}
}
