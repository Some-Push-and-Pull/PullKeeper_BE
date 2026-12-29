package com.pullkeeper.project.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pullkeeper.common.crypto.AccountPasswordCipher;
import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.entity.CrawlRunStatus;
import com.pullkeeper.project.ProjectErrorCode;
import com.pullkeeper.project.dto.ProjectCreateRequest;
import com.pullkeeper.project.dto.ProjectListResponse;
import com.pullkeeper.project.dto.ProjectUpdateRequest;
import com.pullkeeper.project.entity.Project;
import com.pullkeeper.project.entity.RunMode;
import com.pullkeeper.project.entity.TargetAccount;
import com.pullkeeper.project.entity.TargetRole;
import com.pullkeeper.project.repository.ProjectRepository;
import com.pullkeeper.project.repository.ProjectRepository.ProjectWithLatestRun;
import com.pullkeeper.project.repository.TargetAccountRepository;
import com.pullkeeper.project.repository.TargetRoleRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

/** 스프링과 DB 없이 프로젝트의 저장, 조회, 수정 규칙만 확인 (2.1.1 ~ 2.1.3) */
class ProjectServiceTest {

	private static final Long PROJECT = 10L;
	private static final Long ME = 7L;
	private static final Long OTHER = 8L;
	private static final String PASSWORD = "Dummy-pass-01";

	private final ProjectRepository projects = mock(ProjectRepository.class);
	private final TargetRoleRepository roles = mock(TargetRoleRepository.class);
	private final TargetAccountRepository accounts = mock(TargetAccountRepository.class);
	/** 0으로 채운 테스트용 키 */
	private final AccountPasswordCipher cipher =
			new AccountPasswordCipher(Base64.getEncoder().encodeToString(new byte[32]));
	private final ProjectService service =
			new ProjectService(projects, roles, accounts, new ProjectAccess(projects), cipher);

	private final List<TargetRole> savedRoles = new ArrayList<>();
	private final List<TargetAccount> savedAccounts = new ArrayList<>();

	private static ProjectCreateRequest.Role role(String name, String... aliases) {
		return new ProjectCreateRequest.Role(name, List.of(aliases).stream()
				.map(alias -> new ProjectCreateRequest.Account(alias, false, "login-" + alias.strip(), PASSWORD)).toList());
	}

	private static ProjectCreateRequest request(String url, ProjectCreateRequest.Role... roles) {
		return new ProjectCreateRequest(" PushMe 진단 ", url, List.of("admin/*"), RunMode.SAFE, List.of(roles));
	}

	/** DB 대신 번호를 붙여 준다. 역할 번호는 저장한 순서대로 1, 2, 3 */
	private Project create(ProjectCreateRequest request) {
		when(projects.save(any())).thenReturn(Project.builder().id(PROJECT).build());
		when(roles.save(any())).thenAnswer(call -> {
			savedRoles.add(call.getArgument(0));
			return TargetRole.builder().id((long) savedRoles.size()).build();
		});
		when(accounts.saveAll(any())).thenAnswer(call -> {
			Iterable<TargetAccount> list = call.getArgument(0);
			list.forEach(savedAccounts::add);
			return savedAccounts;
		});

		assertThat(service.create(request, ME).projectId()).isEqualTo(PROJECT);

		ArgumentCaptor<Project> saved = ArgumentCaptor.forClass(Project.class);
		verify(projects).save(saved.capture());
		return saved.getValue();
	}

	private void assertNothingSaved(ProjectCreateRequest request, ProjectErrorCode code) {
		assertThatThrownBy(() -> service.create(request, ME)).isInstanceOfSatisfying(BusinessException.class,
				e -> assertThat(e.getErrorCode()).isEqualTo(code));
		verifyNoInteractions(projects, roles, accounts);
	}

	@Test
	@DisplayName("프로젝트는 이름의 앞뒤 공백, 주소 끝의 /, 제외 경로를 정리해 만든 회원과 함께 저장한다")
	void savesProject() {
		Project saved = create(request("http://pushme.test:5173/", role("관리자", "admin")));

		assertThat(saved.getName()).isEqualTo("PushMe 진단");
		assertThat(saved.getTargetBaseUrl()).isEqualTo("http://pushme.test:5173");
		assertThat(saved.getExcludedPaths()).containsExactly("/admin/*");
		assertThat(saved.getDefaultRunMode()).isEqualTo(RunMode.SAFE);
		assertThat(saved.getCreatedBy()).isEqualTo(ME);
		assertThat(saved.getCurrentCrawlRunId()).isNull();
	}

	@Test
	@DisplayName("역할은 위에서부터 1, 2로 저장하고, 순서 없는 비로그인 역할을 마지막에 자동으로 넣는다")
	void savesRolesInOrder() {
		create(request("http://a.test", role(" 관리자 ", "admin"), role("사원", "staff1")));

		assertThat(savedRoles).extracting(TargetRole::getDisplayName).containsExactly("관리자", "사원", "비로그인");
		assertThat(savedRoles).extracting(TargetRole::getRoleKey).containsExactly("role1", "role2", "anonymous");
		assertThat(savedRoles).extracting(TargetRole::getRankLevel).containsExactly(1, 2, null);
		assertThat(savedRoles).extracting(TargetRole::isAnonymous).containsExactly(false, false, true);
		assertThat(savedRoles).extracting(TargetRole::getProjectId).containsOnly(PROJECT);
	}

	@Test
	@DisplayName("계정은 자기 역할에 붙고, 비밀번호는 암호문으로 저장한다. 같은 비밀번호도 암호문은 다르다")
	void savesAccountsEncrypted() {
		create(request("http://a.test", role("관리자", "admin"), role("사원", "staff1", " staff2 ")));

		assertThat(savedAccounts).extracting(TargetAccount::getAlias).containsExactly("admin", "staff1", "staff2");
		assertThat(savedAccounts).extracting(TargetAccount::getTargetRoleId).containsExactly(1L, 2L, 2L);
		assertThat(savedAccounts).extracting(TargetAccount::getLoginId)
				.containsExactly("login-admin", "login-staff1", "login-staff2");
		assertThat(savedAccounts).allSatisfy(a -> {
			assertThat(new String(a.getPasswordEnc())).doesNotContain(PASSWORD);
			assertThat(cipher.decrypt(a.getPasswordEnc())).isEqualTo(PASSWORD);
		});
		assertThat(savedAccounts.get(0).getPasswordEnc()).isNotEqualTo(savedAccounts.get(1).getPasswordEnc());
	}

	@Test
	@DisplayName("일회용으로 고른 계정만 일회용으로 저장한다")
	void savesDisposable() {
		create(request("http://a.test", new ProjectCreateRequest.Role("사원", List.of(
				new ProjectCreateRequest.Account("staff1", true, "a", PASSWORD),
				new ProjectCreateRequest.Account("staff2", false, "b", PASSWORD)))));

		assertThat(savedAccounts).extracting(TargetAccount::isDisposable).containsExactly(true, false);
	}

	@Test
	@DisplayName("직급 이름이 겹치면 아무것도 저장하지 않는다. 비로그인도 이미 있는 이름이다")
	void rejectsDuplicatedRoleName() {
		assertNothingSaved(request("http://a.test", role("사원", "a"), role(" 사원 ", "b")),
				ProjectErrorCode.DUPLICATED_NAME);
		assertNothingSaved(request("http://a.test", role("비로그인", "a")), ProjectErrorCode.DUPLICATED_NAME);
	}

	@Test
	@DisplayName("계정 별칭은 역할이 달라도 겹치면 아무것도 저장하지 않는다")
	void rejectsDuplicatedAlias() {
		assertNothingSaved(request("http://a.test", role("관리자", "a"), role("사원", " a ")),
				ProjectErrorCode.DUPLICATED_NAME);
		assertNothingSaved(request("http://a.test", role("사원", "a", "a")), ProjectErrorCode.DUPLICATED_NAME);
	}

	@ParameterizedTest
	@ValueSource(strings = { "pushme.test", "ftp://a.test", "javascript:alert(1)", "http://", "https:///path",
			"http://a b.test" })
	@DisplayName("http://나 https://로 시작하는 주소가 아니면 아무것도 저장하지 않는다")
	void rejectsInvalidUrl(String url) {
		assertNothingSaved(request(url, role("관리자", "admin")), ProjectErrorCode.INVALID_TARGET_URL);
	}

	@ParameterizedTest
	@CsvSource({ "https://a.test, https://a.test", "https://a.test///, https://a.test",
			"' http://a.test:5173/app/ ', http://a.test:5173/app", "HTTP://a.test, HTTP://a.test" })
	@DisplayName("대상 URL은 앞뒤 공백과 끝의 /만 떼고 그대로 쓴다")
	void normalizesTargetUrl(String raw, String expected) {
		assertThat(ProjectService.normalizeTargetUrl(raw)).isEqualTo(expected);
	}

	@Test
	@DisplayName("제외 경로는 /로 시작하게 맞추고 겹친 것은 하나만 남긴다. 주소 전체를 적은 것은 그대로 둔다")
	void normalizesExcludedPaths() {
		assertThat(ProjectService.normalizePaths(List.of("admin/*", " /admin/* ", "/logs", "https://a.test/x")))
				.containsExactly("/admin/*", "/logs", "https://a.test/x");
		assertThat(ProjectService.normalizePaths(null)).isEmpty();
	}

	@Test
	@DisplayName("목록은 조회한 순서 그대로 주고, 실행한 적이 없으면 최근 실행은 null이다")
	void lists() {
		LocalDateTime at = LocalDateTime.of(2026, 12, 29, 10, 0);
		when(projects.findAllWithLatestRun(ME)).thenReturn(List.of(
				new ProjectWithLatestRun(Project.builder().id(12L).name("새것").build(), null),
				new ProjectWithLatestRun(Project.builder().id(11L).name("옛것").currentCrawlRunId(3L).build(),
						CrawlRun.builder().id(5L).status(CrawlRunStatus.FAILED).createdAt(at).build())));

		List<ProjectListResponse.Item> list = service.list(ME).projects();

		assertThat(list).extracting(ProjectListResponse.Item::projectId).containsExactly(12L, 11L);
		assertThat(list.get(0).latestRun()).isNull();
		// 마지막으로 성공한 실행(3)과 가장 최근 실행(5)은 다를 수 있다
		assertThat(list.get(1).currentCrawlRunId()).isEqualTo(3L);
		assertThat(list.get(1).latestRun())
				.isEqualTo(new ProjectListResponse.LatestRun(5L, CrawlRunStatus.FAILED, at));
		assertThat(service.list(OTHER).projects()).isEmpty();
	}

	@Test
	@DisplayName("내 프로젝트는 보이고, 남의 프로젝트와 없는 프로젝트는 똑같이 404다")
	void showsOnlyMine() {
		when(projects.findByIdAndCreatedBy(PROJECT, ME))
				.thenReturn(Optional.of(Project.builder().id(PROJECT).name("내 것").build()));

		assertThat(service.get(PROJECT, ME).name()).isEqualTo("내 것");
		assertThat(service.get(PROJECT, ME).excludedPaths()).isEmpty();
		assertNotFound(PROJECT, OTHER);
		assertNotFound(999L, ME);
	}

	/** 이미 구조 파악을 한 번 끝낸 내 프로젝트 */
	private Project savedProject() {
		Project project = Project.builder().id(PROJECT).name("원래 이름").targetBaseUrl("http://old.test")
				.excludedPaths(List.of("/old")).defaultRunMode(RunMode.SAFE).currentCrawlRunId(3L).createdBy(ME).build();
		when(projects.findByIdAndCreatedBy(PROJECT, ME)).thenReturn(Optional.of(project));
		return project;
	}

	private static void assertProject(Project project, String name, String url, List<String> paths, RunMode mode) {
		assertThat(project.getName()).isEqualTo(name);
		assertThat(project.getTargetBaseUrl()).isEqualTo(url);
		assertThat(project.getExcludedPaths()).isEqualTo(paths);
		assertThat(project.getDefaultRunMode()).isEqualTo(mode);
		// 마지막으로 성공한 실행과 만든 회원은 고칠 수 없는 칸
		assertThat(project.getCurrentCrawlRunId()).isEqualTo(3L);
		assertThat(project.getCreatedBy()).isEqualTo(ME);
	}

	@Test
	@DisplayName("보낸 칸만 바뀌고 나머지는 그대로다")
	void updatesOnlySentFields() {
		Project project = savedProject();

		assertThat(service.update(PROJECT, new ProjectUpdateRequest(" 새 이름 ", null, null, null), ME).projectId())
				.isEqualTo(PROJECT);
		assertProject(project, "새 이름", "http://old.test", List.of("/old"), RunMode.SAFE);

		service.update(PROJECT, new ProjectUpdateRequest(null, null, null, RunMode.FULL), ME);
		assertProject(project, "새 이름", "http://old.test", List.of("/old"), RunMode.FULL);

		service.update(PROJECT, new ProjectUpdateRequest(null, null, null, null), ME);
		assertProject(project, "새 이름", "http://old.test", List.of("/old"), RunMode.FULL);
	}

	@Test
	@DisplayName("고칠 때도 만들 때와 똑같이 URL과 제외 범위를 정리한다. 제외 범위는 목록 전체를 바꾸고 빈 목록이면 비운다")
	void normalizesOnUpdate() {
		Project project = savedProject();

		service.update(PROJECT, new ProjectUpdateRequest(null, "https://new.test/", List.of("admin/*"), null), ME);
		assertProject(project, "원래 이름", "https://new.test", List.of("/admin/*"), RunMode.SAFE);

		service.update(PROJECT, new ProjectUpdateRequest(null, null, List.of(), null), ME);
		assertProject(project, "원래 이름", "https://new.test", List.of(), RunMode.SAFE);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "ftp://a.test", "http://" })
	@DisplayName("URL이 틀리면 함께 보낸 이름도 바뀌지 않는다")
	void rejectsInvalidUrlOnUpdate(String url) {
		Project project = savedProject();

		assertThatThrownBy(() -> service.update(PROJECT, new ProjectUpdateRequest("새 이름", url, null, null), ME))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.getErrorCode()).isEqualTo(ProjectErrorCode.INVALID_TARGET_URL));
		assertProject(project, "원래 이름", "http://old.test", List.of("/old"), RunMode.SAFE);
	}

	@Test
	@DisplayName("남의 프로젝트는 고칠 수 없고 404다")
	void rejectsUpdateOfOthers() {
		Project project = savedProject();

		assertThatThrownBy(() -> service.update(PROJECT, new ProjectUpdateRequest("새 이름", null, null, null), OTHER))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.getErrorCode()).isEqualTo(ProjectErrorCode.PROJECT_NOT_FOUND));
		assertThat(project.getName()).isEqualTo("원래 이름");
	}

	private void assertNotFound(Long projectId, Long userId) {
		assertThatThrownBy(() -> service.get(projectId, userId)).isInstanceOfSatisfying(BusinessException.class, e -> {
			assertThat(e.getErrorCode()).isEqualTo(ProjectErrorCode.PROJECT_NOT_FOUND);
			assertThat(e.getErrorCode().status()).isEqualTo(404);
		});
	}
}
