package com.pullkeeper.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.pullkeeper.auth.AuthErrorCode;
import com.pullkeeper.auth.dto.LoginRequest;
import com.pullkeeper.auth.dto.PasswordResetConfirmRequest;
import com.pullkeeper.auth.dto.PasswordResetRequest;
import com.pullkeeper.auth.dto.TokenResponse;
import com.pullkeeper.auth.service.AccountRecoveryService;
import com.pullkeeper.auth.service.AuthService;
import com.pullkeeper.auth.service.IssuedTokens;
import com.pullkeeper.auth.service.PasswordResetService;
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
	private final PasswordResetService passwordReset = mock(PasswordResetService.class);
	private final MockMvc mvc = MockMvcBuilders
			.standaloneSetup(new AuthController(service, recovery, passwordReset, new RefreshTokenCookie(true)))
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

	private void assertPost(String path, String content, int status, String body) throws Exception {
		MockHttpServletResponse response =
				send(post("/api/auth" + path).contentType(MediaType.APPLICATION_JSON).content(content));
		assertThat(response.getStatus()).isEqualTo(status);
		assertThat(response.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(body);
	}

	private static String error(String code, String message) {
		return "{\"error\":{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}}";
	}

	private void assertFindId(String email, int status, String body) throws Exception {
		assertPost("/find-id", "{\"email\":\"" + email + "\"}", status, body);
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
		assertFindId("tester", 400, error("VALIDATION_ERROR", "email: 이메일 주소를 확인하세요."));
		assertFindId("", 400, error("VALIDATION_ERROR", "email: 이메일을 입력하세요."));
		verifyNoMoreInteractions(recovery);
	}

	@Test
	@DisplayName("AUTH-007: 아이디와 이메일을 맞춰 넘기고 202와 빈 본문만 준다. 형식이 틀리면 400이다")
	void sendPasswordResetLink() throws Exception {
		assertPost("/password-reset", "{\"loginId\":\" Tester01 \",\"email\":\"Tester@Example.com\"}", 202, "{\"data\":null}");
		verify(passwordReset).sendLink(new PasswordResetRequest("tester01", "tester@example.com"));

		assertPost("/password-reset", "{\"email\":\"tester@example.com\"}", 400,
				error("VALIDATION_ERROR", "loginId: 아이디를 입력하세요."));
		assertPost("/password-reset", "{\"loginId\":\"tester01\",\"email\":\"tester\"}", 400,
				error("VALIDATION_ERROR", "email: 이메일 주소를 확인하세요."));
		verifyNoMoreInteractions(passwordReset);
	}

	private static String confirm(String password) {
		return "{\"token\":\"dummy-token\",\"newPassword\":\"" + password + "\"}";
	}

	@Test
	@DisplayName("AUTH-008: 규칙에 맞지 않는 비밀번호면 링크를 쓰기 전에 400이다")
	void changePasswordChecksPolicyFirst() throws Exception {
		assertPost("/password-reset/confirm", confirm("short1"), 400, error("VALIDATION_ERROR",
				"newPassword: 영문, 숫자, 특수문자 중 2종 이상을 섞어 8~64자로 입력하세요. 공백은 쓸 수 없습니다."));
		verifyNoMoreInteractions(passwordReset);
	}

	@Test
	@DisplayName("AUTH-008: 바꾸면 200과 빈 본문만 준다. 못 쓰는 링크면 400 INVALID_TOKEN이다")
	void changePassword() throws Exception {
		assertPost("/password-reset/confirm", confirm("New-pass-02"), 200, "{\"data\":null}");
		verify(passwordReset).changePassword(new PasswordResetConfirmRequest("dummy-token", "New-pass-02"));

		doThrow(new BusinessException(AuthErrorCode.INVALID_TOKEN)).when(passwordReset)
				.changePassword(new PasswordResetConfirmRequest("dummy-token", "New-pass-02"));
		assertPost("/password-reset/confirm", confirm("New-pass-02"), 400,
				error("INVALID_TOKEN", "링크가 만료되었거나 이미 쓴 링크입니다."));
	}

	@Test
	@DisplayName("설정으로 Secure만 끌 수 있고 나머지 보호는 그대로다")
	void secureCanBeTurnedOff() {
		assertThat(new RefreshTokenCookie(false).issue(new MockHttpServletRequest(), "dummy-refresh").toString().split("; "))
				.contains("HttpOnly", "SameSite=Strict").doesNotContain("Secure");
	}
}
