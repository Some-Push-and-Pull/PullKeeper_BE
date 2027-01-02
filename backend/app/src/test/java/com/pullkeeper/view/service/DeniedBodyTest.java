package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 200번대로 온 권한 거부와 일반 실패를 나누는 규칙 (3.7.3) */
class DeniedBodyTest {

	private final JsonMapper json = JsonMapper.builder().build();

	private boolean denied(int status, String body) {
		return DeniedBody.isDenied(new EngineResult.Call("role1#11", null, null, "GET", "http://sample.test/api/a", null, null, status,
				null, body, null, 1000L, null, null, null), json);
	}

	@Test
	@DisplayName("거부 코드가 있거나, 실패이면서 권한이 없다는 문구가 있으면 권한 거부다")
	void findsDenied() {
		assertThat(List.of("{\"success\":false,\"message\":\"접근 권한이 없습니다\"}", "{\"code\":\"ACCESS_DENIED\"}",
				"{\"error\":{\"code\":\"FORBIDDEN\",\"message\":\"no\"}}", "{\"success\":false,\"msg\":\"권한 부족\"}"))
				.allMatch(body -> denied(200, body));
	}

	@Test
	@DisplayName("중복 저장 같은 실패, 데이터에 든 거부라는 글자, 잘린 본문, JSON이 아닌 본문은 권한 거부가 아니다")
	void ignoresOtherFailure() {
		assertThat(List.of("{\"success\":false,\"message\":\"이미 저장된 값입니다\"}", "{\"success\":true,\"message\":\"권한이 없습니다\"}",
				"{\"id\":1,\"status\":\"ACCESS_DENIED\"}", "{\"success\":false,\"message\":\"권한이 없습", "<p>권한이 없습니다</p>", ""))
				.noneMatch(body -> denied(200, body));
		assertThat(denied(200, null)).isFalse();
	}

	@Test
	@DisplayName("실패이면서 이유가 권한이나 로그인이면 엔진처럼 권한 거부다")
	void matchesEngineRefusal() {
		assertThat(List.of("\"message\":\"로그인이 필요합니다.\"", "\"message\":\"로그인 후 이용해 주세요\"", "\"message\":\"접근할 수 없는 메뉴입니다\"",
				"\"code\":403", "\"errorCode\":\"401\"", "\"detail\":\"You must log in\"", "\"reason\":\"unauthenticated\""))
				.allMatch(reason -> denied(200, "{\"success\":false," + reason + "}"));
	}

	@Test
	@DisplayName("한글이 유니코드 번호로 적힌 JSON도 권한 거부를 찾는다")
	void readsEscapedKorean() {
		assertThat(denied(200, "{\"success\":false,\"message\":\"\\uad8c\\ud55c\\uc774 \\uc5c6\\uc2b5\\ub2c8\\ub2e4\"}")).isTrue();
		assertThat(denied(200, "{\"success\":false,\"message\":\"\\uc774\\ubbf8 \\uc800\\uc7a5\\ub428\"}")).isFalse();
	}

	@Test
	@DisplayName("로그인이나 인증이라는 글자가 있어도 다른 이유의 실패이거나 성공이면 권한 거부가 아니다")
	void ignoresFailureLikeRefusal() {
		assertThat(List.of("\"message\":\"이미 사용 중인 로그인 아이디입니다\"", "\"message\":\"인증번호가 틀렸습니다\"",
				"\"message\":\"File type not allowed\"", "\"code\":\"DUPLICATED\",\"id\":403"))
				.noneMatch(reason -> denied(200, "{\"success\":false," + reason + "}"));
		assertThat(denied(200, "{\"success\":true,\"message\":\"로그인이 필요합니다\"}")).isFalse();
		assertThat(denied(200, "{\"message\":\"로그인이 필요합니다\"}")).isFalse();
	}

	@Test
	@DisplayName("200번대가 아닌 응답은 상태 코드로 판정하므로 보지 않는다")
	void ignoresErrorStatus() {
		assertThat(denied(403, "{\"code\":\"FORBIDDEN\"}")).isFalse();
	}
}
