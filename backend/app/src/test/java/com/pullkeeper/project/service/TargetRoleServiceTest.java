package com.pullkeeper.project.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.project.ProjectErrorCode;
import com.pullkeeper.project.dto.TargetRoleListResponse.Account;
import com.pullkeeper.project.dto.TargetRoleListResponse.Role;
import com.pullkeeper.project.entity.Project;
import com.pullkeeper.project.entity.TargetAccount;
import com.pullkeeper.project.entity.TargetRole;
import com.pullkeeper.project.repository.ProjectRepository;
import com.pullkeeper.project.repository.TargetAccountRepository;
import com.pullkeeper.project.repository.TargetRoleRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 스프링과 DB 없이 역할과 계정 보기의 규칙만 확인 (2.2.1, PROJ-007) */
class TargetRoleServiceTest {

	private static final Long PROJECT = 10L;
	private static final Long ME = 7L;
	private static final Long OTHER = 8L;

	private final ProjectRepository projects = mock(ProjectRepository.class);
	private final TargetRoleRepository roles = mock(TargetRoleRepository.class);
	private final TargetAccountRepository accounts = mock(TargetAccountRepository.class);
	private final TargetRoleService service =
			new TargetRoleService(new ProjectAccess(projects), new TargetRoleReader(roles, accounts));

	private static TargetRole role(Long id, String name, Integer rank) {
		return TargetRole.builder().id(id).projectId(PROJECT).displayName(name).rankLevel(rank)
				.anonymous(rank == null).build();
	}

	private static TargetAccount account(Long id, Long roleId, String alias, boolean disposable) {
		return TargetAccount.builder().id(id).targetRoleId(roleId).alias(alias).loginId("login-" + alias)
				.disposable(disposable).passwordEnc(new byte[] { 1 }).build();
	}

	@BeforeEach
	void ownProject() {
		when(projects.findByIdAndCreatedBy(PROJECT, ME))
				.thenReturn(Optional.of(Project.builder().id(PROJECT).build()));
	}

	/** 저장한 순서(번호)는 사원, 비로그인, 관리자, 팀장. 숨긴 것을 빼는 조회만 흉내 냄 */
	private void savedRoles() {
		when(roles.findByProjectIdAndHiddenAtIsNullOrderById(PROJECT)).thenReturn(List.of(
				role(1L, "사원", 3), role(2L, "비로그인", null), role(3L, "관리자", 1), role(4L, "팀장", 2)));
		when(accounts.findByTargetRoleIdInAndHiddenAtIsNullOrderById(List.of(3L, 4L, 1L, 2L))).thenReturn(List.of(
				account(21L, 1L, "staff1", false), account(22L, 1L, "staff2", true), account(23L, 3L, "admin", false),
				account(24L, 4L, "lead1", false)));
	}

	@Test
	@DisplayName("저장한 순서와 상관없이 직급이 높은 역할부터 나오고 비로그인은 맨 뒤다")
	void ordersByRank() {
		savedRoles();
		List<Role> list = service.list(PROJECT, ME).roles();

		assertThat(list).extracting(Role::displayName).containsExactly("관리자", "팀장", "사원", "비로그인");
		assertThat(list).extracting(Role::rankLevel).containsExactly(1, 2, 3, null);
		assertThat(list).extracting(Role::isAnonymous).containsExactly(false, false, false, true);
	}

	@Test
	@DisplayName("계정은 자기 역할 아래에 나오고, 비로그인의 계정은 빈 목록이다")
	void groupsAccounts() {
		savedRoles();
		List<Role> list = service.list(PROJECT, ME).roles();

		assertThat(list).extracting(Role::roleId).containsExactly(3L, 4L, 1L, 2L);
		assertThat(list.get(0).accounts()).extracting(Account::alias).containsExactly("admin");
		assertThat(list.get(2).accounts()).containsExactly(
				new Account(21L, "staff1", "login-staff1", false, null),
				new Account(22L, "staff2", "login-staff2", true, null));
		assertThat(list.get(3).accounts()).isEmpty();
	}

	@Test
	@DisplayName("직급 순서가 같은 역할은 먼저 저장한 것부터 나온다")
	void keepsSavedOrderForSameRank() {
		when(roles.findByProjectIdAndHiddenAtIsNullOrderById(PROJECT)).thenReturn(List.of(
				role(1L, "구매자", 2), role(2L, "판매자", 2), role(3L, "관리자", 1)));

		assertThat(service.list(PROJECT, ME).roles()).extracting(Role::displayName)
				.containsExactly("관리자", "구매자", "판매자");
	}

	@Test
	@DisplayName("남의 프로젝트와 없는 프로젝트는 똑같이 404이고, 역할과 계정을 조회하지 않는다")
	void rejectsOthers() {
		assertNotFound(PROJECT, OTHER);
		assertNotFound(999L, ME);
		verifyNoInteractions(roles, accounts);
	}

	private void assertNotFound(Long projectId, Long userId) {
		assertThatThrownBy(() -> service.list(projectId, userId)).isInstanceOfSatisfying(BusinessException.class,
				e -> assertThat(e.getErrorCode()).isEqualTo(ProjectErrorCode.PROJECT_NOT_FOUND));
	}
}
