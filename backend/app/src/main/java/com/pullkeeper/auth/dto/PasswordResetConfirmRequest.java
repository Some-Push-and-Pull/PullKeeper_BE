package com.pullkeeper.auth.dto;

import com.pullkeeper.auth.validation.PasswordPolicy;
import jakarta.validation.constraints.NotBlank;

/** AUTH-008 요청. 비밀번호가 규칙에 맞지 않으면 여기서 400이라 링크를 다시 쓸 수 있음 */
public record PasswordResetConfirmRequest(
		@NotBlank(message = "메일의 링크를 다시 열어 주세요.") String token,
		@PasswordPolicy String newPassword) {

	/** 요청이 로그에 찍혀도 토큰과 비밀번호가 보이지 않게 함 */
	@Override
	public String toString() {
		return "PasswordResetConfirmRequest[token=***, newPassword=***]";
	}
}
