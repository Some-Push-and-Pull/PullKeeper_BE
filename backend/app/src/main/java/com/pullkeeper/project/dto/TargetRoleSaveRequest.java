package com.pullkeeper.project.dto;

import com.pullkeeper.project.validation.PasswordForNewAccount;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** PROJ-006 요청. 목록에 없는 역할과 계정은 지운 것으로 봄. sameRankAsAbove와 groupName은 1/4부터 받음 */
public record TargetRoleSaveRequest(
		@NotEmpty(message = "역할을 하나 이상 넣어 주세요.") List<@NotNull @Valid Role> roles) {

	/** 목록의 순서가 직급 순서. roleId가 없으면 새 역할 */
	public record Role(
			Long roleId,
			@NotBlank(message = "직급 이름을 입력하세요.") @Size(max = 50, message = "50자까지 쓸 수 있습니다.") String displayName,
			@NotEmpty(message = "계정을 하나 이상 넣어 주세요.") List<@NotNull @Valid Account> accounts) {
	}

	/** accountId가 없으면 새 계정 */
	@PasswordForNewAccount
	public record Account(
			Long accountId,
			@NotBlank(message = "별칭을 입력하세요.") @Size(max = 50, message = "50자까지 쓸 수 있습니다.") String alias,
			@NotNull(message = "일회용인지 골라 주세요.") Boolean isDisposable,
			@NotBlank(message = "아이디를 입력하세요.") @Size(max = 255, message = "255자까지 쓸 수 있습니다.") String loginId,
			@Size(max = 120, message = "120자까지 쓸 수 있습니다.") String password) {

		public boolean hasPassword() {
			return password != null && !password.isEmpty();
		}

		/** 요청이 로그에 찍혀도 비밀번호가 보이지 않게 함 */
		@Override
		public String toString() {
			return "Account[alias=" + alias + ", password=***]";
		}
	}
}
