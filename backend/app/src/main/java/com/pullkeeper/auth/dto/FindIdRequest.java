package com.pullkeeper.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Locale;

/** AUTH-006 요청 */
public record FindIdRequest(
		@NotBlank(message = "이메일을 입력하세요.") @Email(message = "이메일 주소를 확인하세요.")
		@Size(max = 255, message = "255자까지 쓸 수 있습니다.") String email) {

	/** 가입할 때(SignupRequest)와 똑같이 맞춰야 회원을 찾고 횟수도 함께 셈 */
	public FindIdRequest {
		email = email == null ? null : email.strip().toLowerCase(Locale.ROOT);
	}

	/** 요청이 로그에 찍혀도 이메일이 보이지 않게 함 */
	@Override
	public String toString() {
		return "FindIdRequest[email=***]";
	}
}
