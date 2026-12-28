package com.pullkeeper.auth.controller;

import com.pullkeeper.auth.service.RefreshTokenStore;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import org.springframework.http.ResponseCookie;

/** refresh token 쿠키. 화면의 자바스크립트가 읽을 수 없고, 다른 사이트에서 보낸 요청에는 붙지 않음 */
final class RefreshTokenCookie {

	static final String NAME = "pk_refresh";

	private RefreshTokenCookie() {
	}

	static ResponseCookie issue(HttpServletRequest request, String refreshToken) {
		return build(request, refreshToken, RefreshTokenStore.LIFETIME);
	}

	/** 브라우저의 쿠키를 지움. 만들 때와 경로가 같아야 지워짐 */
	static ResponseCookie clear(HttpServletRequest request) {
		return build(request, "", Duration.ZERO);
	}

	/** Secure여도 브라우저는 localhost의 http를 예외로 허용 */
	private static ResponseCookie build(HttpServletRequest request, String value, Duration maxAge) {
		return ResponseCookie.from(NAME, value)
				.httpOnly(true)
				.secure(true)
				.sameSite("Strict")
				.path(request.getContextPath() + "/auth")
				.maxAge(maxAge)
				.build();
	}
}
