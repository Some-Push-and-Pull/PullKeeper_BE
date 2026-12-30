package com.pullkeeper.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Locale;

/** AUTH-007 요청. 가입할 때와 같은 형식만 받음 */
public record PasswordResetRequest(
		@NotNull(message = "아이디를 입력하세요.")
		@Pattern(regexp = SignupRequest.LOGIN_ID_PATTERN, message = "영문 소문자, 숫자, 밑줄로 4~20자를 입력하세요.") String loginId,
		@NotBlank(message = "이메일을 입력하세요.") @Email(message = "이메일 주소를 확인하세요.")
		@Size(max = 255, message = "255자까지 쓸 수 있습니다.") String email) {

	/** 로그인(LoginRequest)과 가입(SignupRequest)에서 맞추는 것과 똑같이 맞춤 */
	public PasswordResetRequest {
		loginId = loginId == null ? null : loginId.strip().toLowerCase(Locale.ROOT);
		email = email == null ? null : email.strip().toLowerCase(Locale.ROOT);
	}

	/** 요청이 로그에 찍혀도 이메일이 보이지 않게 함 */
	@Override
	public String toString() {
		return "PasswordResetRequest[loginId=" + loginId + ", email=***]";
	}
}
