package com.pullkeeper.auth.controller;

import com.pullkeeper.auth.service.RefreshTokenStore;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseCookie;

/** refresh token 쿠키. 화면의 자바스크립트가 읽을 수 없고, 다른 사이트에서 보낸 요청에는 붙지 않음 */
final class RefreshTokenCookie {

	static final String NAME = "pk_refresh";

	private RefreshTokenCookie() {
	}

	/** Secure여도 브라우저는 localhost의 http를 예외로 허용 */
	static ResponseCookie issue(HttpServletRequest request, String refreshToken) {
		return ResponseCookie.from(NAME, refreshToken)
				.httpOnly(true)
				.secure(true)
				.sameSite("Strict")
				.path(request.getContextPath() + "/auth")
				.maxAge(RefreshTokenStore.LIFETIME)
				.build();
	}
}
