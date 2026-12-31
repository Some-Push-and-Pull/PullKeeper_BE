package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.pullkeeper.view.entity.Exchange;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** 내보내는 파일의 토큰, 쿠키, 비밀번호 가리기만 확인 (4.5.1, 4.5.3). 값은 모두 더미 */
class ExportMaskTest {

	private final ExportMask mask = new ExportMask();

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"Authorization   | Bearer dummy1234              | Bearer {{token}}",
			"cookie          | SESSION=dummy1234; lang=ko    | {{cookie}}",
			"X-CSRF-Token    | dummy1234                     | {{X-CSRF-Token}}",
			"x-api-key       | dummy1234                     | {{x-api-key}}",
			"accept          | application/json              | application/json",
			"referer         | http://a.test/docs?token=abc&page=1 | http://a.test/docs?token={{token}}&page=1"})
	@DisplayName("로그인에 쓰는 요청 헤더는 변수로 바꾸고 나머지는 그대로 둔다")
	void requestHeaders(String name, String value, String expected) {
		assertThat(mask.requestHeader(name, value)).isEqualTo(expected);
	}

	@Test
	@DisplayName("요청 본문의 토큰과 비밀번호는 변수로 바꾸고, 쓴 변수 이름을 모은다")
	void requestBody() {
		assertThat(mask.requestBody("{\"id\":\"kim\",\"password\":\"[가림:비밀번호:12]\",\"csrfToken\" : \"abc\",\"memo\":\"a \\\"b\\\"\"}"))
				.isEqualTo("{\"id\":\"kim\",\"password\":\"{{password}}\",\"csrfToken\" : \"{{csrfToken}}\",\"memo\":\"a \\\"b\\\"\"}");
		assertThat(mask.variables()).containsExactly("csrfToken", "password");
	}

	@Test
	@DisplayName("응답의 토큰, 비밀번호, Set-Cookie는 [가림]이고 잘린 본문의 마지막 값도 가린다")
	void response() {
		assertThat(mask.responseBody("{\"accessToken\":\"abc\",\"name\":\"kim\",\"data\":{\"refreshToken\":\"잘린 값"))
				.isEqualTo("{\"accessToken\":\"[가림]\",\"name\":\"kim\",\"data\":{\"refreshToken\":\"[가림]");
		assertThat(mask.responseBody("<input type=\"hidden\" name=\"_csrf\" value=\"abc\"><input name=\"title\" value=\"abc\">"))
				.isEqualTo("<input type=\"hidden\" name=\"_csrf\" value=\"[가림]\"><input name=\"title\" value=\"abc\">");
		assertThat(mask.responseHeader("Set-Cookie", "SESSION=abc; Path=/")).isEqualTo("[가림]");
		assertThat(mask.responseHeader("location", "/login?resetToken=abc")).isEqualTo("/login?resetToken=[가림]");
		assertThat(mask.responseHeader("content-type", "text/html")).isEqualTo("text/html");
	}

	@Test
	@DisplayName("실행에서 본 토큰은 다른 이름으로 나와도 가리고, 짧은 값과 날짜는 가리지 않는다")
	void hidesSeenValues() {
		mask.learn(Exchange.builder().url("http://a.test/x?resetToken=url%2Bdummy1")
				.reqHeadersJson(Map.of("authorization", "Bearer dummy-access-1", "cookie", "SID=dummysid01; day=2026-12-30; lang=korean"))
				.resHeadersJson(Map.of("set-cookie", "NEXT=dummynext1; Path=/\nOTHER=dummyother2")).build(),
				"_csrf=dummycsrf1&title=dummytitle1", "{\"refreshToken\":\"dummyrefresh1\"}");
		assertThat(mask.hide("dummy-access-1 dummysid01 dummynext1 dummyother2 dummycsrf1 dummyrefresh1 url+dummy1"))
				.isEqualTo("[가림] [가림] [가림] [가림] [가림] [가림] [가림]");
		assertThat(mask.hide("2026-12-30 korean dummytitle1")).isEqualTo("2026-12-30 korean dummytitle1");
		assertThat(mask.hide("a eyJhbGciOi.eyJzdWIi.sig_1 b")).isEqualTo("a [가림] b");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '`', value = {
			"<a href=\"/reset?token=abc\">재설정</a> | <a href=\"/reset?token=[가림]\">재설정</a>",
			"<a href='/x?page=2&amp;resetToken=abc#top'> | <a href='/x?page=2&amp;resetToken=[가림]#top'>",
			"{\"link\":\"/x?page=2\\u0026token=abc\"} | {\"link\":\"/x?page=2\\u0026token=[가림]\"}",
			"/callback#access_token=abc&state=ok | /callback#access_token=[가림]&state=ok",
			"<input value=\"abc\" type=\"hidden\" name=\"_csrf\"> | <input value=\"[가림]\" type=\"hidden\" name=\"_csrf\">",
			"<meta content='abc' name='csrf-token'> | <meta content='[가림]' name='csrf-token'>",
			"{\"tokens\":[\"abc\", \"d\\\"e\"],\"n\":1} | {\"tokens\":[\"[가림]\", \"[가림]\"],\"n\":1}",
			"{\"tokens\":[\"abc\",\"잘린 값 | {\"tokens\":[\"[가림]\",\"[가림]"})
	@DisplayName("응답의 링크, value가 먼저 적힌 칸, 목록에 든 토큰도 가린다")
	void responseTokenPlaces(String body, String expected) {
		assertThat(mask.responseBody(body)).isEqualTo(expected);
	}

	@ParameterizedTest
	@ValueSource(strings = {"<a href=\"/docs?page=2&sort=new\">2</a>", "<input value=\"abc\" name=\"title\"><input name=\"_csrf\">",
			"{\"tags\":[\"공지\",\"token\"],\"tokens\":[],\"list\":[{\"id\":\"a\"}]}", "{\"tokens\":[1,2],\"title\":\"a = b\"}"})
	@DisplayName("토큰이 아닌 링크, 칸, 목록은 그대로 둔다")
	void keepsOrdinaryValues(String body) {
		assertThat(mask.responseBody(body)).isEqualTo(body);
	}

	@Test
	@DisplayName("링크, value가 먼저 적힌 칸, 목록에서 본 토큰은 다른 곳에 나와도 가린다")
	void hidesValuesSeenInNewPlaces() {
		mask.learn(Exchange.builder().url("http://a.test/x").reqHeadersJson(Map.of()).build(), "{\"tokens\":[\"dummyreqlist1\"]}",
				"<a href='/reset?token=dummylink01'><input value='dummycsrf1' name='_csrf'>{\"tokens\":[\"dummylist01\"],\"tags\":[\"dummytag001\"]}");
		assertThat(mask.hide("dummyreqlist1 dummylink01 dummycsrf1 dummylist01 dummytag001"))
				.isEqualTo("[가림] [가림] [가림] [가림] dummytag001");
	}

	@Test
	@DisplayName("아주 긴 목록도 오류 없이 처리한다")
	void longList() {
		String items = "\"dummytoken1\",".repeat(200_000);
		assertThat(mask.responseBody("{\"tokens\":[" + items)).doesNotContain("dummytoken1");
	}

	@ParameterizedTest
	@CsvSource({"/reset/eyJhbGciOi, /reset/{가림}", "/files/0123456789abcdef0123456789abcdef, /files/{가림}",
			"/reset/a1b2c3d4e5f6g7h8i9j0, /reset/{가림}", "/api/documents/{id}, /api/documents/{id}", "/, /"})
	@DisplayName("경로에 든 토큰만 가린다")
	void paths(String path, String expected) {
		assertThat(ExportMask.path(path)).isEqualTo(expected);
	}
}
