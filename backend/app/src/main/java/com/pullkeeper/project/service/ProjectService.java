package com.pullkeeper.project.service;

import com.pullkeeper.common.crypto.AccountPasswordCipher;
import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.project.ProjectErrorCode;
import com.pullkeeper.project.dto.ProjectCreateRequest;
import com.pullkeeper.project.dto.ProjectIdResponse;
import com.pullkeeper.project.dto.ProjectListResponse;
import com.pullkeeper.project.dto.ProjectResponse;
import com.pullkeeper.project.dto.ProjectUpdateRequest;
import com.pullkeeper.project.entity.Project;
import com.pullkeeper.project.entity.TargetAccount;
import com.pullkeeper.project.entity.TargetRole;
import com.pullkeeper.project.repository.ProjectRepository;
import com.pullkeeper.project.repository.TargetAccountRepository;
import com.pullkeeper.project.repository.TargetRoleRepository;
import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 프로젝트 만들기, 보기, 고치기 (2.1.1 ~ 2.1.3). 읽기만 하는 것이 기본이고, 저장하는 메서드에만 @Transactional을 붙인다 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class ProjectService {

	private static final String ANONYMOUS_KEY = "anonymous";
	private static final String ANONYMOUS_NAME = "비로그인";

	private final ProjectRepository projects;
	private final TargetRoleRepository roles;
	private final TargetAccountRepository accounts;
	private final ProjectAccess projectAccess;
	private final AccountPasswordCipher cipher;

	/** 프로젝트, 역할, 계정을 함께 저장한다. 하나라도 실패하면 아무것도 저장하지 않는다 */
	@Transactional
	public ProjectIdResponse create(ProjectCreateRequest request, Long userId) {
		requireUniqueNames(request.roles().stream().map(ProjectCreateRequest.Role::displayName),
				request.roles().stream().flatMap(r -> r.accounts().stream()).map(ProjectCreateRequest.Account::alias));
		Project project = projects.save(Project.builder()
				.name(request.name().strip())
				.targetBaseUrl(normalizeTargetUrl(request.targetBaseUrl()))
				.excludedPaths(normalizePaths(request.excludedPaths()))
				.defaultRunMode(request.defaultRunMode())
				.createdBy(userId)
				.build());

		int rank = 0;
		for (ProjectCreateRequest.Role r : request.roles()) {
			rank++;
			TargetRole role = roles.save(TargetRole.builder()
					.projectId(project.getId())
					.roleKey("role" + rank)
					.displayName(r.displayName().strip())
					.rankLevel(rank)
					.build());
			accounts.saveAll(r.accounts().stream().map(a -> TargetAccount.builder()
					.targetRoleId(role.getId())
					.alias(a.alias().strip())
					.disposable(a.isDisposable())
					.loginId(a.loginId())
					.passwordEnc(cipher.encrypt(a.password()))
					.build()).toList());
		}
		// 비로그인 역할은 서버가 넣는다. 직급 순서는 비워 둔다
		roles.save(TargetRole.builder()
				.projectId(project.getId())
				.roleKey(ANONYMOUS_KEY)
				.displayName(ANONYMOUS_NAME)
				.anonymous(true)
				.build());
		return new ProjectIdResponse(project.getId());
	}

	public ProjectListResponse list(Long userId) {
		return new ProjectListResponse(projects.findAllWithLatestRun(userId).stream()
				.map(row -> ProjectListResponse.Item.of(row.project(), row.latestRun()))
				.toList());
	}

	public ProjectResponse get(Long projectId, Long userId) {
		return ProjectResponse.of(projectAccess.requireOwned(projectId, userId));
	}

	/** 보낸 칸만 바꿈. 실행은 시작할 때 복사한 설정을 쓰므로 이미 만든 실행은 그대로임 (2.1.3) */
	@Transactional
	public ProjectIdResponse update(Long projectId, ProjectUpdateRequest request, Long userId) {
		Project project = projectAccess.requireOwned(projectId, userId);
		project.change(
				request.name() == null ? null : request.name().strip(),
				request.targetBaseUrl() == null ? null : normalizeTargetUrl(request.targetBaseUrl()),
				request.excludedPaths() == null ? null : normalizePaths(request.excludedPaths()),
				request.defaultRunMode());
		return new ProjectIdResponse(projectId);
	}

	/** 실행이 완료됐을 때만 부른다. 이 값이 있어야 API 시각화 탭이 열린다 (2.4.3) */
	@Transactional
	public void changeCurrentRun(Long projectId, Long crawlRunId) {
		projects.findById(projectId).orElseThrow().completeCrawl(crawlRunId);
	}

	/** 비로그인은 모든 프로젝트에 있으므로 이미 쓴 이름으로 봄 (2.2.1) */
	static void requireUniqueNames(Stream<String> roleNames, Stream<String> aliases) {
		Set<String> usedNames = new HashSet<>(Set.of(ANONYMOUS_NAME));
		Set<String> usedAliases = new HashSet<>();
		if (!roleNames.allMatch(name -> usedNames.add(name.strip()))
				|| !aliases.allMatch(alias -> usedAliases.add(alias.strip()))) {
			throw new BusinessException(ProjectErrorCode.DUPLICATED_NAME);
		}
	}

	static String normalizeTargetUrl(String raw) {
		String url = raw.strip().replaceAll("/+$", "");
		try {
			URI uri = URI.create(url);
			if (uri.getHost() != null
					&& ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
				return url;
			}
		} catch (IllegalArgumentException e) {
			// 주소 형식이 아니다. 아래에서 같은 에러로 답한다
		}
		throw new BusinessException(ProjectErrorCode.INVALID_TARGET_URL);
	}

	/** 주소 전체를 적은 것은 그대로 두고, 경로만 적은 것은 /로 시작하게 맞춘다 */
	static List<String> normalizePaths(List<String> paths) {
		return paths == null ? List.of() : paths.stream()
				.map(String::strip)
				.map(p -> p.startsWith("/") || p.matches("(?i)https?://.*") ? p : "/" + p)
				.distinct()
				.toList();
	}
}
