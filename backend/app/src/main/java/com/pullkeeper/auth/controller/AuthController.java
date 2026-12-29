package com.pullkeeper.auth.controller;

import com.pullkeeper.auth.dto.FindIdRequest;
import com.pullkeeper.auth.dto.LoginRequest;
import com.pullkeeper.auth.dto.PasswordResetConfirmRequest;
import com.pullkeeper.auth.dto.PasswordResetRequest;
import com.pullkeeper.auth.dto.SignupRequest;
import com.pullkeeper.auth.dto.TokenResponse;
import com.pullkeeper.auth.service.AccountRecoveryService;
import com.pullkeeper.auth.service.AuthService;
import com.pullkeeper.auth.service.IssuedTokens;
import com.pullkeeper.auth.service.PasswordResetService;
import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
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
	private final AccountRecoveryService accountRecoveryService;
	private final PasswordResetService passwordResetService;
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
		return withCookie(servletRequest, authService.login(request));
	}

	/** 쿠키가 없거나, 만료됐거나, 이미 쓴 토큰이면 401과 함께 쿠키도 지움 */
	@Operation(summary = "AUTH-003 토큰 다시 받기")
	@PostMapping("/refresh")
	public ResponseEntity<ApiResponse<TokenResponse>> refresh(
			@CookieValue(name = RefreshTokenCookie.NAME, required = false) String refreshToken,
			HttpServletRequest servletRequest, HttpServletResponse servletResponse) {
		try {
			return withCookie(servletRequest, authService.refresh(refreshToken));
		} catch (BusinessException e) {
			servletResponse.setHeader(HttpHeaders.SET_COOKIE, refreshTokenCookie.clear(servletRequest).toString());
			throw e;
		}
	}

	/** access token이 만료됐거나 쿠키가 없어도 성공으로 답함 */
	@Operation(summary = "AUTH-004 로그아웃")
	@PostMapping("/logout")
	public ResponseEntity<ApiResponse<Void>> logout(
			@CookieValue(name = RefreshTokenCookie.NAME, required = false) String refreshToken,
			HttpServletRequest servletRequest) {
		authService.logout(refreshToken);
		return ResponseEntity.ok()
				.header(HttpHeaders.SET_COOKIE, refreshTokenCookie.clear(servletRequest).toString())
				.body(ApiResponse.empty());
	}

	/** 가입한 이메일이든 아니든 같은 응답. 아이디는 메일로만 보냄 */
	@Operation(summary = "AUTH-006 아이디를 메일로 받기")
	@PostMapping("/find-id")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public ApiResponse<Void> findId(@Valid @RequestBody FindIdRequest request) {
		accountRecoveryService.sendLoginId(request.email());
		return ApiResponse.empty();
	}

	/** 아이디와 이메일이 맞든 틀리든 같은 응답 */
	@Operation(summary = "AUTH-007 비밀번호 재설정 링크 받기")
	@PostMapping("/password-reset")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public ApiResponse<Void> sendPasswordResetLink(@Valid @RequestBody PasswordResetRequest request) {
		passwordResetService.sendLink(request);
		return ApiResponse.empty();
	}

	/** 새 토큰을 주지 않으므로 다시 로그인해야 함 */
	@Operation(summary = "AUTH-008 새 비밀번호 정하기")
	@PostMapping("/password-reset/confirm")
	public ApiResponse<Void> changePassword(@Valid @RequestBody PasswordResetConfirmRequest request) {
		passwordResetService.changePassword(request);
		return ApiResponse.empty();
	}

	private ResponseEntity<ApiResponse<TokenResponse>> withCookie(HttpServletRequest servletRequest,
			IssuedTokens tokens) {
		return ResponseEntity.ok()
				.header(HttpHeaders.SET_COOKIE,
						refreshTokenCookie.issue(servletRequest, tokens.refreshToken()).toString())
				.body(ApiResponse.ok(tokens.body()));
	}
}
