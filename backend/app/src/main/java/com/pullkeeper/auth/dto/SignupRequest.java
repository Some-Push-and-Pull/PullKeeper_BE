package com.pullkeeper.auth.dto;

import com.pullkeeper.auth.validation.PasswordPolicy;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Locale;

/** AUTH-001 요청. "비밀번호 확인" 칸은 화면에서만 비교하고 받지 않음 */
public record SignupRequest(
		@NotNull(message = "아이디를 입력하세요.")
		@Pattern(regexp = SignupRequest.LOGIN_ID_PATTERN, message = "영문 소문자, 숫자, 밑줄로 4~20자를 입력하세요.") String loginId,
		@NotBlank(message = "이메일을 입력하세요.") @Email(message = "이메일 주소를 확인하세요.")
		@Size(max = 255, message = "255자까지 쓸 수 있습니다.") String email,
		@PasswordPolicy String password) {

	public static final String LOGIN_ID_PATTERN = "[a-z0-9_]{4,20}";

	/** 같은 이메일이 대소문자나 공백 차이로 두 번 가입되지 않게 검사 전에 맞춤 */
	public SignupRequest {
		email = email == null ? null : email.strip().toLowerCase(Locale.ROOT);
	}

	/** 요청이 로그에 찍혀도 비밀번호가 보이지 않게 함 */
	@Override
	public String toString() {
		return "SignupRequest[loginId=" + loginId + ", password=***]";
	}
}
