package com.pullkeeper.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.pullkeeper.auth.dto.LoginRequest;
import com.pullkeeper.auth.dto.TokenResponse;
import com.pullkeeper.auth.service.AuthService;
import com.pullkeeper.auth.service.IssuedTokens;
import com.pullkeeper.common.response.ApiResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class AuthControllerTest {

	@Test
	@DisplayName("access token은 본문으로, refresh token은 쿠키로만 내려 준다")
	void refreshTokenOnlyInCookie() {
		LoginRequest request = new LoginRequest("tester01", "Dummy-pass-01");
		TokenResponse body = new TokenResponse("dummy-access", "tester01");
		AuthService service = mock(AuthService.class);
		when(service.login(request)).thenReturn(new IssuedTokens(body, "dummy-refresh"));
		MockHttpServletRequest servletRequest = new MockHttpServletRequest();
		servletRequest.setContextPath("/api");

		ResponseEntity<ApiResponse<TokenResponse>> response =
				new AuthController(service, new RefreshTokenCookie(true)).login(request, servletRequest);

		assertThat(response.getStatusCode().value()).isEqualTo(200);
		assertThat(response.getBody()).isEqualTo(ApiResponse.ok(body));
		assertThat(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE).split("; "))
				.contains("pk_refresh=dummy-refresh", "Path=/api/auth", "Max-Age=1209600", "Secure", "HttpOnly",
						"SameSite=Strict");
	}

	@Test
	@DisplayName("설정으로 Secure만 끌 수 있고 나머지 보호는 그대로다")
	void secureCanBeTurnedOff() {
		assertThat(new RefreshTokenCookie(false).issue(new MockHttpServletRequest(), "dummy-refresh").toString().split("; "))
				.contains("HttpOnly", "SameSite=Strict").doesNotContain("Secure");
	}
}
