package com.pullkeeper.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.pullkeeper.auth.dto.LoginRequest;
import com.pullkeeper.auth.dto.TokenResponse;
import com.pullkeeper.auth.service.AccountRecoveryService;
import com.pullkeeper.auth.service.AuthService;
import com.pullkeeper.auth.service.IssuedTokens;
import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.common.exception.CommonErrorCode;
import com.pullkeeper.common.exception.GlobalExceptionHandler;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** 스프링 서버와 DB 없이, 응답 본문과 쿠키만 확인 */
class AuthControllerTest {

	private static final IssuedTokens TOKENS =
			new IssuedTokens(new TokenResponse("dummy-access", "tester01"), "new-refresh");
	private static final String TOKENS_BODY = "{\"data\":{\"accessToken\":\"dummy-access\",\"displayName\":\"tester01\"}}";

	private final AuthService service = mock(AuthService.class);
	private final AccountRecoveryService recovery = mock(AccountRecoveryService.class);
	private final MockMvc mvc = MockMvcBuilders
			.standaloneSetup(new AuthController(service, recovery, new RefreshTokenCookie(true)))
			.setControllerAdvice(new GlobalExceptionHandler()).build();

	private MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
		return mvc.perform(request.contextPath("/api")).andReturn().getResponse();
	}

	private static void assertResponse(MockHttpServletResponse response, int status, String body, String cookieValue,
			int maxAge) throws Exception {
		assertThat(response.getStatus()).isEqualTo(status);
		assertThat(response.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(body);
		assertThat(response.getHeaders(HttpHeaders.SET_COOKIE)).hasSize(1);
		Cookie cookie = response.getCookie("pk_refresh");
		assertThat(cookie.getValue()).isEqualTo(cookieValue);
		assertThat(cookie.getMaxAge()).isEqualTo(maxAge);
		assertThat(cookie.getPath()).isEqualTo("/api/auth");
		assertThat(cookie.isHttpOnly()).isTrue();
		assertThat(cookie.getSecure()).isTrue();
		assertThat(cookie.getAttribute("SameSite")).isEqualTo("Strict");
	}

	@Test
	@DisplayName("로그인하면 access token은 본문으로, refresh token은 쿠키로만 내려 준다")
	void login() throws Exception {
		when(service.login(new LoginRequest("tester01", "Dummy-pass-01"))).thenReturn(TOKENS);

		assertResponse(send(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"loginId\":\"tester01\",\"password\":\"Dummy-pass-01\"}")), 200, TOKENS_BODY, "new-refresh",
				1_209_600);
	}

	@Test
	@DisplayName("토큰을 다시 받으면 새 access token과 새 쿠키가 나간다")
	void refresh() throws Exception {
		when(service.refresh("old-refresh")).thenReturn(TOKENS);

		assertResponse(send(post("/api/auth/refresh").cookie(new Cookie("pk_refresh", "old-refresh"))), 200, TOKENS_BODY,
				"new-refresh", 1_209_600);
	}

	@Test
	@DisplayName("다시 받지 못하면 401이고 쿠키도 지운다. 쿠키가 없어도 같다")
	void refreshFailureClearsCookie() throws Exception {
		when(service.refresh("used-refresh")).thenThrow(new BusinessException(CommonErrorCode.UNAUTHORIZED));
		when(service.refresh(null)).thenThrow(new BusinessException(CommonErrorCode.UNAUTHORIZED));
		String body = "{\"error\":{\"code\":\"UNAUTHORIZED\",\"message\":\"로그인이 필요합니다.\"}}";

		assertResponse(send(post("/api/auth/refresh").cookie(new Cookie("pk_refresh", "used-refresh"))), 401, body, "", 0);
		assertResponse(send(post("/api/auth/refresh")), 401, body, "", 0);
	}

	@Test
	@DisplayName("로그아웃하면 토큰을 폐기하고 쿠키를 지운다. 쿠키가 없어도 200이다")
	void logout() throws Exception {
		assertResponse(send(post("/api/auth/logout").cookie(new Cookie("pk_refresh", "old-refresh"))), 200,
				"{\"data\":null}", "", 0);
		verify(service).logout("old-refresh");

		assertResponse(send(post("/api/auth/logout")), 200, "{\"data\":null}", "", 0);
	}

	private void assertFindId(String email, int status, String body) throws Exception {
		MockHttpServletResponse response = send(post("/api/auth/find-id").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + email + "\"}"));
		assertThat(response.getStatus()).isEqualTo(status);
		assertThat(response.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(body);
	}

	@Test
	@DisplayName("AUTH-006: 이메일을 가입할 때와 같게 맞춰 넘기고, 202와 빈 본문만 준다")
	void findId() throws Exception {
		assertFindId(" Tester@Example.com ", 202, "{\"data\":null}");
		verify(recovery).sendLoginId("tester@example.com");
	}

	@Test
	@DisplayName("AUTH-006: 이메일이 비었거나 형식이 틀리면 400이고 메일을 보내지 않는다")
	void findIdRejectsInvalidEmail() throws Exception {
		String body = "{\"error\":{\"code\":\"VALIDATION_ERROR\",\"message\":\"email: %s\"}}";
		assertFindId("tester", 400, body.formatted("이메일 주소를 확인하세요."));
		assertFindId("", 400, body.formatted("이메일을 입력하세요."));
		verifyNoMoreInteractions(recovery);
	}

	@Test
	@DisplayName("설정으로 Secure만 끌 수 있고 나머지 보호는 그대로다")
	void secureCanBeTurnedOff() {
		assertThat(new RefreshTokenCookie(false).issue(new MockHttpServletRequest(), "dummy-refresh").toString().split("; "))
				.contains("HttpOnly", "SameSite=Strict").doesNotContain("Secure");
	}
}
