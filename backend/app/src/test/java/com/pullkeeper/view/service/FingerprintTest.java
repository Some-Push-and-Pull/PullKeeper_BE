package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pullkeeper.crawl.entity.SiteType;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

/** 더미 결과 파일로 사이트 유형과 기술 스택을 바꾸는 규칙만 확인 (3.1.2, C.6) */
class FingerprintTest {

	@TempDir Path dir;
	private final JsonMapper json = JsonMapper.builder().build();
	private final EngineResultReader reader = new EngineResultReader(json);

	private Fingerprint read(String content) throws Exception {
		Files.writeString(dir.resolve("01-fingerprint.json"), content);
		return reader.readFingerprint(dir).orElseThrow();
	}

	@Test
	@DisplayName("유형이 SPA로 시작하면 SPA, 그 밖이거나 유형이 없으면 UNDETERMINED로 바꾼다")
	void convertsSiteType() throws Exception {
		assertThat(read("{\"type\":\"SPA (client-rendered)\"}").siteType()).isEqualTo(SiteType.SPA);
		assertThat(read("{\"type\":\"server-rendered / hybrid\"}").siteType()).isEqualTo(SiteType.UNDETERMINED);
		assertThat(read("{}").siteType()).isEqualTo(SiteType.UNDETERMINED);
	}

	@Test
	@DisplayName("기술 스택에 쓰는 칸 다섯 개만 남기고 나머지 칸은 버린다")
	void keepsTechStackFields() throws Exception {
		String kept = """
				"server":"nginx/1.18.0","poweredBy":"Express","markers":{"reactRoot":true,"nuxt":false},
				"techStack":[{"kind":"webServer","name":"nginx","evidence":["첫 응답 헤더 Server: nginx/1.18.0"]}],
				"versionLeaks":[{"header":"Server","value":"nginx/1.18.0","where":"첫 응답"}]""";
		Fingerprint fingerprint = read("{\"target\":\"http://sample.test\",\"type\":\"SPA (client-rendered)\",\"status\":200,"
				+ "\"errorPage\":{\"path\":\"/api/none\",\"status\":404},\"apiDocs\":[],\"siteProfile\":\"spa\"," + kept + "}");
		assertThat(json.readTree(json.writeValueAsString(fingerprint.toTechStackJson()))).isEqualTo(json.readTree("{" + kept + "}"));
	}

	@Test
	@DisplayName("결과 파일에 없는 칸은 넣지 않고, 찾은 것이 없는 빈 목록은 그대로 둔다")
	void skipsMissingFields() throws Exception {
		assertThat(json.writeValueAsString(read("{\"type\":\"SPA\",\"versionLeaks\":[]}").toTechStackJson()))
				.isEqualTo("{\"versionLeaks\":[]}");
	}

	@Test
	@DisplayName("파일이 없으면 비어 있고, 있는데 읽을 수 없으면 어떤 파일인지 알린다")
	void handlesMissingAndBrokenFile() {
		assertThat(reader.readFingerprint(dir)).isEmpty();
		assertThatThrownBy(() -> read("{\"type\":")).isInstanceOf(ResultSaveException.class)
				.hasMessageContaining("01-fingerprint.json");
	}
}
