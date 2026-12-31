package com.pullkeeper.view.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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
				List.of(read(dir, "screen-access.json", EngineResult.Entry[].class)),
				read(dir, "04-replay.json", EngineResult.Replay.class),
				readCalls(dir),
				List.of(read(dir, "04-probe-exchanges.json", EngineResult.Call[].class)));
	}

	/** 삭제 단계의 요청은 전체 실행 모드에서만 따로 생기는 파일에 있음 */
	private List<EngineResult.Call> readCalls(Path dir) {
		List<EngineResult.Call> calls = new ArrayList<>(List.of(read(dir, "03-exchanges.json", EngineResult.Call[].class)));
		if (Files.exists(dir.resolve("05-destructive-exchanges.json"))) {
			calls.addAll(List.of(read(dir, "05-destructive-exchanges.json", EngineResult.Call[].class)));
		}
		return calls;
	}

	/** 데이터의 주인. 엔진이 만들지 못했거나 예전 결과면 파일이 없음 */
	List<ResourceOwnerSaver.Owner> readOwners(Path dir) {
		return Files.exists(dir.resolve("resource-owners.json"))
				? List.of(read(dir, "resource-owners.json", ResourceOwnerSaver.Owner[].class)) : List.of();
	}

	/** 화면 이동. 예전 결과면 파일이 없음 */
	List<ScreenEdgeSaver.Edge> readEdges(Path dir) {
		return Files.exists(dir.resolve("screen-edges.json"))
				? List.of(read(dir, "screen-edges.json", ScreenEdgeSaver.Edge[].class)) : List.of();
	}

	/** 사이트 유형과 기술 스택. 예전 결과면 파일이 없음 */
	Optional<Fingerprint> readFingerprint(Path dir) {
		return Files.exists(dir.resolve("01-fingerprint.json"))
				? Optional.of(read(dir, "01-fingerprint.json", Fingerprint.class)) : Optional.empty();
	}

	private <T> T read(Path dir, String name, Class<T> type) {
		try {
			return json.readValue(Files.readString(dir.resolve(name)), type);
		} catch (IOException | RuntimeException e) {
			throw new ResultSaveException("엔진 결과 파일을 읽을 수 없음: " + name, e);
		}
	}
}
