package com.pullkeeper.project.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.pullkeeper.project.dto.ProjectCreateRequest.Account;
import com.pullkeeper.project.dto.ProjectCreateRequest.Role;
import com.pullkeeper.project.entity.RunMode;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** PROJ-001 요청의 필수 칸과 길이만 확인 (2.1.1, 2.2.1) */
class ProjectCreateRequestTest {

	private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();
	private static final String URL = "http://a.test";
	private static final Account ACCOUNT = new Account("admin", false, "admin01", "Dummy-pass-01");
	private static final List<Role> ROLES = List.of(new Role("관리자", List.of(ACCOUNT)));

	private static ProjectCreateRequest project(String name, String url, RunMode mode, List<Role> roles) {
		return new ProjectCreateRequest(name, url, null, mode, roles);
	}

	private static ProjectCreateRequest withRole(Role role) {
		return project("p", URL, RunMode.SAFE, List.of(role));
	}

	private static ProjectCreateRequest withAccount(String alias, Boolean disposable, String loginId, String password) {
		return withRole(new Role("관리자", List.of(new Account(alias, disposable, loginId, password))));
	}

	/** 잘못된 칸이 그 칸 하나뿐인지 확인 */
	private static void assertInvalid(ProjectCreateRequest request, String field) {
		assertThat(VALIDATOR.validate(request)).extracting(v -> v.getPropertyPath().toString()).containsExactly(field);
	}

	@Test
	@DisplayName("필수 칸을 모두 채우면 통과한다. 제외 범위는 없어도 된다")
	void acceptsValid() {
		assertThat(VALIDATOR.validate(project("p".repeat(100), URL, RunMode.FULL, ROLES))).isEmpty();
	}

	@Test
	@DisplayName("프로젝트의 필수 칸이 비었거나 너무 길면 그 칸이 걸린다")
	void rejectsProjectFields() {
		assertInvalid(project(" ", URL, RunMode.SAFE, ROLES), "name");
		assertInvalid(project("p".repeat(101), URL, RunMode.SAFE, ROLES), "name");
		assertInvalid(project("p", null, RunMode.SAFE, ROLES), "targetBaseUrl");
		assertInvalid(project("p", "http://" + "a".repeat(494), RunMode.SAFE, ROLES), "targetBaseUrl");
		assertInvalid(project("p", URL, null, ROLES), "defaultRunMode");
		assertInvalid(new ProjectCreateRequest("p", URL, List.of("/admin", " "), RunMode.SAFE, ROLES),
				"excludedPaths[1].<list element>");
	}

	@Test
	@DisplayName("제외 범위는 50개, 한 줄에 500자까지 된다")
	void limitsExcludedPaths() {
		String longest = "/" + "a".repeat(499);
		assertThat(VALIDATOR.validate(withPaths(Collections.nCopies(50, longest)))).isEmpty();
		assertInvalid(withPaths(Collections.nCopies(51, "/admin")), "excludedPaths");
		assertInvalid(withPaths(List.of("/admin", longest + "a")), "excludedPaths[1].<list element>");
	}

	private static ProjectCreateRequest withPaths(List<String> paths) {
		return new ProjectCreateRequest("p", URL, paths, RunMode.SAFE, ROLES);
	}

	@Test
	@DisplayName("역할은 하나 이상, 역할마다 계정도 하나 이상 있어야 한다")
	void requiresRoleAndAccount() {
		assertInvalid(project("p", URL, RunMode.SAFE, null), "roles");
		assertInvalid(project("p", URL, RunMode.SAFE, List.of()), "roles");
		assertInvalid(withRole(new Role("관리자", List.of())), "roles[0].accounts");
		assertInvalid(withRole(new Role(" ", List.of(ACCOUNT))), "roles[0].displayName");
		assertInvalid(withRole(new Role("가".repeat(51), List.of(ACCOUNT))), "roles[0].displayName");
	}

	@Test
	@DisplayName("별칭, 일회용 여부, 아이디, 비밀번호 중 빈 칸이 있으면 그 칸이 걸린다")
	void rejectsAccountFields() {
		assertInvalid(withAccount("", false, "a", "b"), "roles[0].accounts[0].alias");
		assertInvalid(withAccount("admin", null, "a", "b"), "roles[0].accounts[0].isDisposable");
		assertInvalid(withAccount("admin", false, " ", "b"), "roles[0].accounts[0].loginId");
		assertInvalid(withAccount("admin", false, "a", ""), "roles[0].accounts[0].password");
		assertInvalid(withAccount("admin", false, "a", "b".repeat(121)), "roles[0].accounts[0].password");
		assertInvalid(withAccount("a".repeat(51), false, "a", "b"), "roles[0].accounts[0].alias");
		assertInvalid(withAccount("admin", false, "a".repeat(256), "b"), "roles[0].accounts[0].loginId");
	}

	@Test
	@DisplayName("요청 전체가 로그에 찍혀도 테스트 계정의 비밀번호와 아이디가 보이지 않는다")
	void hidesAccount() {
		assertThat(project("p", URL, RunMode.SAFE, ROLES).toString())
				.contains("admin").doesNotContain("Dummy-pass-01", "admin01");
	}
}
