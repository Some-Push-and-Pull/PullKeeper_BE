package com.pullkeeper.auth.dto;

import jakarta.validation.constraints.NotBlank;
import java.util.Locale;

/** AUTH-002 요청. 아이디 형식이 틀려도 400이 아니라 없는 아이디와 똑같이 401 */
public record LoginRequest(
		@NotBlank(message = "아이디를 입력하세요.") String loginId,
		@NotBlank(message = "비밀번호를 입력하세요.") String password) {

	/** 대소문자나 공백을 바꿔 가며 잠금을 피하지 못하게 맞춤 (1.1.2) */
	public LoginRequest {
		loginId = loginId == null ? null : loginId.strip().toLowerCase(Locale.ROOT);
	}

	/** 요청이 로그에 찍혀도 비밀번호가 보이지 않게 함 */
	@Override
	public String toString() {
		return "LoginRequest[loginId=" + loginId + ", password=***]";
	}
}
