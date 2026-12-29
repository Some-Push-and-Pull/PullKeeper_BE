package com.pullkeeper.project.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pullkeeper.common.crypto.AccountPasswordCipher;
import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.common.exception.CommonErrorCode;
import com.pullkeeper.common.exception.ErrorCode;
import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.repository.CrawlRunRepository;
import com.pullkeeper.project.ProjectErrorCode;
import com.pullkeeper.project.dto.TargetRoleSaveRequest;
import com.pullkeeper.project.dto.TargetRoleSaveRequest.Account;
import com.pullkeeper.project.dto.TargetRoleSaveRequest.Role;
import com.pullkeeper.project.entity.Project;
import com.pullkeeper.project.entity.TargetAccount;
import com.pullkeeper.project.entity.TargetRole;
import com.pullkeeper.project.repository.ProjectRepository;
import com.pullkeeper.project.repository.TargetAccountRepository;
import com.pullkeeper.project.repository.TargetRoleRepository;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InOrder;

/** 스프링과 DB 없이 역할과 계정을 고치고 지우고 숨기는 규칙만 확인 (2.2.1, PROJ-006) */
class TargetRoleSaveServiceTest {

	private static final Long PROJECT = 10L;
	private static final Long ME = 7L;
	private static final byte[] OLD_PASSWORD = { 1, 2, 3 };

	private final ProjectRepository projects = mock(ProjectRepository.class);
	private final TargetRoleRepository roles = mock(TargetRoleRepository.class);
	private final TargetAccountRepository accounts = mock(TargetAccountRepository.class);
	private final CrawlRunRepository runs = mock(CrawlRunRepository.class);
	/** 0으로 채운 테스트용 키 */
	private final AccountPasswordCipher cipher =
			new AccountPasswordCipher(Base64.getEncoder().encodeToString(new byte[32]));
	private final TargetRoleSaveService service =
			new TargetRoleSaveService(new ProjectAccess(projects), roles, accounts, runs, cipher);

	private final TargetRole admin = role(1L, "role1", "관리자", 1).build();
	private final TargetRole staff = role(2L, "role2", "사원", 2).build();
	private final TargetRole hidden = role(3L, "role3", "인턴", 3).hiddenAt(LocalDateTime.now()).build();
	private final TargetRole anonymous = role(4L, "anonymous", "비로그인", null).anonymous(true).build();
	private final TargetAccount admin1 = account(21L, 1L, "admin1");
	private final TargetAccount staff1 = account(22L, 2L, "staff1");
	private final TargetAccount staff2 = account(23L, 2L, "staff2");

	private static TargetRole.TargetRoleBuilder role(Long id, String key, String name, Integer rank) {
		return TargetRole.builder().id(id).projectId(PROJECT).roleKey(key).displayName(name).rankLevel(rank);
	}

	private static TargetAccount account(Long id, Long roleId, String alias) {
		return TargetAccount.builder().id(id).targetRoleId(roleId).alias(alias).loginId("login-" + alias)
				.passwordEnc(OLD_PASSWORD).build();
	}

	/** 비밀번호를 바꾸지 않고 그대로 다시 보낸 계정 */
	private static Account same(TargetAccount a) {
		return new Account(a.getId(), a.getAlias(), false, a.getLoginId(), null);
	}

	private static Account added(String alias) {
		return new Account(null, alias, true, "login-" + alias, "Dummy-pass-01");
	}

	private void save(Role... requested) {
		assertThat(service.save(PROJECT, new TargetRoleSaveRequest(List.of(requested)), ME).projectId()).isEqualTo(PROJECT);
	}

	/** 역할과 계정이 이 번호인 설정 사본을 가진 실행 */
	private static CrawlRun run(int roleId, Integer... accountIds) {
		return CrawlRun.builder().configSnapshotJson(Map.of("roles", List.of(Map.of("roleId", roleId, "accounts",
				List.of(accountIds).stream().map(id -> Map.of("accountId", id)).toList())))).build();
	}

	@BeforeEach
	void savedRoles() {
		when(projects.findForUpdate(PROJECT, ME)).thenReturn(Optional.of(Project.builder().id(PROJECT).build()));
		when(roles.findByProjectId(PROJECT)).thenReturn(List.of(admin, staff, hidden, anonymous));
		when(accounts.findByTargetRoleIdInAndHiddenAtIsNullOrderById(anyCollection()))
				.thenReturn(List.of(admin1, staff1, staff2));
		when(roles.save(any())).thenReturn(TargetRole.builder().id(100L).build());
	}

	@Test
	@DisplayName("순서와 이름을 바꾸면 직급 순서와 이름만 바뀌고 역할 키는 그대로다. 비로그인도 그대로다")
	void reordersAndRenames() {
		save(new Role(2L, "사원", List.of(same(staff1), same(staff2))), new Role(1L, " 대표 ", List.of(same(admin1))));

		assertThat(staff.getRankLevel()).isEqualTo(1);
		assertThat(admin.getRankLevel()).isEqualTo(2);
		assertThat(admin.getDisplayName()).isEqualTo("대표");
		assertThat(List.of(admin, staff)).extracting(TargetRole::getRoleKey).containsExactly("role1", "role2");
		assertThat(anonymous.getHiddenAt()).isNull();
		assertThat(anonymous.getRankLevel()).isNull();
		verify(roles, never()).save(any());
		verify(accounts, never()).save(any());
		verify(roles).deleteAll(List.of());
		verify(accounts).deleteAll(List.of());
	}

	@Test
	@DisplayName("새 역할의 키는 숨긴 역할까지 세어 겹치지 않게 만들고, 새 계정의 비밀번호는 암호문으로 저장한다")
	void addsRoleAndAccount() {
		save(new Role(1L, "관리자", List.of(same(admin1))), new Role(2L, "사원", List.of(same(staff1), same(staff2))),
				new Role(null, "팀장", List.of(added(" lead1 "))));

		ArgumentCaptor<TargetRole> role = ArgumentCaptor.forClass(TargetRole.class);
		verify(roles).save(role.capture());
		assertThat(role.getValue().getRoleKey()).isEqualTo("role4");
		assertThat(role.getValue().getRankLevel()).isEqualTo(3);
		assertThat(role.getValue().getProjectId()).isEqualTo(PROJECT);
		ArgumentCaptor<TargetAccount> account = ArgumentCaptor.forClass(TargetAccount.class);
		verify(accounts).save(account.capture());
		assertThat(account.getValue().getTargetRoleId()).isEqualTo(100L);
		assertThat(account.getValue().getAlias()).isEqualTo("lead1");
		assertThat(account.getValue().isDisposable()).isTrue();
		assertThat(new String(account.getValue().getPasswordEnc())).doesNotContain("Dummy-pass-01");
		assertThat(cipher.decrypt(account.getValue().getPasswordEnc())).isEqualTo("Dummy-pass-01");
	}

	@Test
	@DisplayName("비밀번호를 보내지 않거나 비워 보내면 저장된 값을 그대로 두고, 보낸 계정만 바꾼다")
	void keepsPasswordUnlessSent() {
		save(new Role(1L, "관리자", List.of(new Account(21L, "boss", true, "new-login", ""))),
				new Role(2L, "사원", List.of(same(staff1), new Account(23L, "staff2", false, "login-staff2", "New-pass-02"))));

		assertThat(admin1.getAlias()).isEqualTo("boss");
		assertThat(admin1.getLoginId()).isEqualTo("new-login");
		assertThat(admin1.isDisposable()).isTrue();
		assertThat(admin1.getPasswordEnc()).isEqualTo(OLD_PASSWORD);
		assertThat(staff1.getPasswordEnc()).isEqualTo(OLD_PASSWORD);
		assertThat(cipher.decrypt(staff2.getPasswordEnc())).isEqualTo("New-pass-02");
	}

	@Test
	@DisplayName("요청에 없는 것 중 실행이 쓴 역할과 계정은 비밀번호를 남긴 채 숨기고, 쓰지 않은 계정만 지운다")
	void hidesUsedOnes() {
		when(runs.findByProjectId(PROJECT)).thenReturn(List.of(run(1, 21), run(2, 22)));

		save(new Role(1L, "관리자", List.of(same(admin1))));

		assertThat(staff.getHiddenAt()).isNotNull();
		assertThat(staff1.getHiddenAt()).isNotNull();
		assertThat(staff1.getPasswordEnc()).isEqualTo(OLD_PASSWORD);
		assertThat(admin.getHiddenAt()).isNull();
		assertThat(admin1.getHiddenAt()).isNull();
		verify(accounts).deleteAll(List.of(staff2));
		verify(roles).deleteAll(List.of());
	}

	@Test
	@DisplayName("어느 실행도 쓰지 않은 역할은 계정을 먼저 지운 뒤 지운다")
	void deletesUnusedOnes() {
		when(runs.findByProjectId(PROJECT))
				.thenReturn(List.of(run(1, 21), CrawlRun.builder().configSnapshotJson(Map.of()).build()));

		save(new Role(2L, "사원", List.of(same(staff1))), new Role(1L, "관리자", List.of(same(admin1))));
		verify(accounts).deleteAll(List.of(staff2));

		save(new Role(1L, "관리자", List.of(same(admin1))));
		InOrder order = inOrder(accounts, roles);
		order.verify(accounts).deleteAll(ArgumentMatchers.<List<TargetAccount>>argThat(
				list -> list.size() == 2 && list.containsAll(List.of(staff1, staff2))));
		order.verify(roles).deleteAll(List.of(staff));
		assertThat(staff.getHiddenAt()).isNull();
	}

	private void assertNothingChanged(ErrorCode code, Role... requested) {
		assertThatThrownBy(() -> service.save(PROJECT, new TargetRoleSaveRequest(List.of(requested)), ME))
				.isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(code));
		assertThat(admin.getDisplayName()).isEqualTo("관리자");
		assertThat(admin.getRankLevel()).isEqualTo(1);
		verify(roles, never()).save(any());
		verify(accounts, never()).save(any());
		verify(roles, never()).deleteAll(any());
		verify(accounts, never()).deleteAll(any());
	}

	@Test
	@DisplayName("이름이나 별칭이 겹치거나 같은 번호를 두 번 보내면 아무것도 바꾸지 않는다")
	void rejectsDuplicates() {
		assertNothingChanged(ProjectErrorCode.DUPLICATED_NAME, new Role(1L, "대표", List.of(same(admin1))),
				new Role(2L, "대표", List.of(same(staff1))));
		assertNothingChanged(ProjectErrorCode.DUPLICATED_NAME, new Role(1L, "비로그인", List.of(same(admin1))));
		assertNothingChanged(ProjectErrorCode.DUPLICATED_NAME, new Role(1L, "대표", List.of(same(admin1), added("admin1"))));
		assertNothingChanged(CommonErrorCode.VALIDATION_ERROR, new Role(1L, "대표", List.of(same(admin1))),
				new Role(1L, "팀장", List.of(added("lead1"))));
		assertNothingChanged(CommonErrorCode.VALIDATION_ERROR, new Role(1L, "대표", List.of(same(admin1),
				new Account(21L, "admin2", false, "login", null))));
	}

	@Test
	@DisplayName("없는 역할, 숨긴 역할, 비로그인의 번호는 404이고 아무것도 바꾸지 않는다")
	void rejectsUnknownRole() {
		for (Long id : List.of(999L, 3L, 4L)) {
			assertNothingChanged(ProjectErrorCode.ROLE_NOT_FOUND, new Role(1L, "대표", List.of(same(admin1))),
					new Role(id, "팀장", List.of(added("lead1"))));
		}
	}

	@Test
	@DisplayName("없는 계정, 다른 역할의 계정, 새 역할에 붙인 있던 계정은 404이고 아무것도 바꾸지 않는다")
	void rejectsUnknownAccount() {
		Account unknown = new Account(999L, "x", false, "login", null);
		assertNothingChanged(ProjectErrorCode.ACCOUNT_NOT_FOUND, new Role(1L, "대표", List.of(unknown)));
		assertNothingChanged(ProjectErrorCode.ACCOUNT_NOT_FOUND, new Role(1L, "대표", List.of(same(staff1))));
		assertNothingChanged(ProjectErrorCode.ACCOUNT_NOT_FOUND, new Role(null, "팀장", List.of(same(staff1))));
	}

	@Test
	@DisplayName("남의 프로젝트는 404이고, 역할과 계정을 조회하지 않는다")
	void rejectsOthers() {
		assertThatThrownBy(() -> service.save(PROJECT, new TargetRoleSaveRequest(List.of()), 8L))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.getErrorCode()).isEqualTo(ProjectErrorCode.PROJECT_NOT_FOUND));
		verify(roles, never()).findByProjectId(any());
		verifyNoInteractions(accounts, runs);
	}
}
