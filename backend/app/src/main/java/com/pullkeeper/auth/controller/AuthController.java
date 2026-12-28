package com.pullkeeper.auth.controller;

import com.pullkeeper.auth.dto.LoginRequest;
import com.pullkeeper.auth.dto.SignupRequest;
import com.pullkeeper.auth.dto.TokenResponse;
import com.pullkeeper.auth.service.AuthService;
import com.pullkeeper.auth.service.IssuedTokens;
import com.pullkeeper.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "로그인")
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

	private final AuthService authService;
	private final RefreshTokenCookie refreshTokenCookie;

	/** 이미 가입된 이메일이어도 같은 응답. 만든 회원의 정보를 넣으면 가입 여부가 드러남 */
	@Operation(summary = "AUTH-001 회원가입")
	@PostMapping("/signup")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public ApiResponse<Void> signup(@Valid @RequestBody SignupRequest request) {
		authService.signup(request);
		return ApiResponse.empty();
	}

	/** access token은 본문으로, refresh token은 쿠키로만 내려 줌 */
	@Operation(summary = "AUTH-002 로그인")
	@PostMapping("/login")
	public ResponseEntity<ApiResponse<TokenResponse>> login(@Valid @RequestBody LoginRequest request,
			HttpServletRequest servletRequest) {
		IssuedTokens tokens = authService.login(request);
		return ResponseEntity.ok()
				.header(HttpHeaders.SET_COOKIE,
						refreshTokenCookie.issue(servletRequest, tokens.refreshToken()).toString())
				.body(ApiResponse.ok(tokens.body()));
	}
}
