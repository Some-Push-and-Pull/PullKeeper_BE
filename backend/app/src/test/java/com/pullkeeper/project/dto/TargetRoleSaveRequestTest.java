package com.pullkeeper.project.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.pullkeeper.project.dto.TargetRoleSaveRequest.Account;
import com.pullkeeper.project.dto.TargetRoleSaveRequest.Role;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** PROJ-006 요청의 필수 칸과 길이만 확인 (2.2.1) */
class TargetRoleSaveRequestTest {

	private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();
	private static final Account SAVED = new Account(21L, "admin", false, "admin01", null);

	private static TargetRoleSaveRequest withRole(String name, List<Account> accounts) {
		return new TargetRoleSaveRequest(List.of(new Role(1L, name, accounts)));
	}

	/** 잘못된 칸이 그 칸 하나뿐인지 확인 */
	private static void assertInvalid(TargetRoleSaveRequest request, String field) {
		assertThat(VALIDATOR.validate(request)).extracting(v -> v.getPropertyPath().toString()).containsExactly(field);
	}

	private static void assertInvalid(Account account, String field) {
		assertInvalid(withRole("관리자", List.of(account)), "roles[0].accounts[0]." + field);
	}

	@Test
	@DisplayName("비밀번호는 새 계정만 필수다. 있던 계정은 비워도 된다")
	void requiresPasswordForNewAccount() {
		assertThat(VALIDATOR.validate(withRole("관리자", List.of(SAVED, new Account(22L, "a2", false, "a", ""),
				new Account(null, "a3", true, "a", "Dummy-pass-01"))))).isEmpty();
		assertInvalid(new Account(null, "admin", false, "a", null), "password");
		assertInvalid(new Account(null, "admin", false, "a", ""), "password");
		assertInvalid(new Account(21L, "admin", false, "a", "b".repeat(121)), "password");
	}

	@Test
	@DisplayName("빈 칸이나 너무 긴 칸이 있으면 그 칸이 걸린다")
	void rejectsInvalid() {
		assertInvalid(new TargetRoleSaveRequest(List.of()), "roles");
		assertInvalid(withRole("관리자", List.of()), "roles[0].accounts");
		assertInvalid(withRole(" ", List.of(SAVED)), "roles[0].displayName");
		assertInvalid(withRole("가".repeat(51), List.of(SAVED)), "roles[0].displayName");
		assertInvalid(new Account(21L, " ", false, "a", null), "alias");
		assertInvalid(new Account(21L, "a".repeat(51), false, "a", null), "alias");
		assertInvalid(new Account(21L, "admin", null, "a", null), "isDisposable");
		assertInvalid(new Account(21L, "admin", false, "", null), "loginId");
		assertInvalid(new Account(21L, "admin", false, "a".repeat(256), null), "loginId");
	}

	@Test
	@DisplayName("요청 전체가 로그에 찍혀도 비밀번호가 보이지 않는다")
	void hidesPassword() {
		assertThat(withRole("관리자", List.of(new Account(null, "admin", false, "admin01", "Dummy-pass-01"))).toString())
				.contains("admin").doesNotContain("Dummy-pass-01", "admin01");
	}
}
