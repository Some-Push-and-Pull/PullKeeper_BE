package com.pullkeeper.crawl.entity;

import com.pullkeeper.project.entity.Project;
import com.pullkeeper.project.entity.RunMode;
import com.pullkeeper.project.service.TargetRoleReader.RoleAccounts;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 구조 파악 실행 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "crawl_runs")
public class CrawlRun {

	/** 구조 파악 실행 ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 프로젝트 ID (projects.id) */
	@Column(nullable = false)
	private Long projectId;

	/** 상태 */
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private CrawlRunStatus status;

	/** 실행 모드 */
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private RunMode runMode;

	/** 사이트 유형 */
	@Enumerated(EnumType.STRING)
	private SiteType siteType;

	/** 기술 스택 */
	@JdbcTypeCode(SqlTypes.JSON)
	private Map<String, Object> techStackJson;

	/** 실행 당시 설정 */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(nullable = false)
	private Map<String, Object> configSnapshotJson;

	/** 진행 상황 */
	@JdbcTypeCode(SqlTypes.JSON)
	private Map<String, Object> progressJson;

	/** 종료 이유 */
	@Column(length = 100)
	private String stopReason;

	/** 결과 폴더 */
	@Column(length = 300, nullable = false)
	private String resultDir;

	/** 오류 메시지 */
	@Column(length = 2000)
	private String errorMessage;

	/** 요청 회원 ID (users.id) */
	@Column(nullable = false)
	private Long requestedBy;

	/** 시작 일시 */
	@Column(secondPrecision = 0)
	private LocalDateTime startedAt;

	/** 종료 일시 */
	@Column(secondPrecision = 0)
	private LocalDateTime finishedAt;

	/** 생성 일시 */
	@CreationTimestamp
	@Column(secondPrecision = 0, nullable = false, updatable = false)
	private LocalDateTime createdAt;

	/**
	 * 실행 당시의 주소, 제외 경로, 역할의 이름과 직급 순서, 계정 별칭을 복사해 둔다.
	 * 나중에 프로젝트나 역할을 고쳐도 이 실행은 바뀌지 않는다. 비밀번호와 로그인 ID는 넣지 않는다.
	 */
	public static CrawlRun queued(Project project, List<RoleAccounts> roles, RunMode mode, Long userId) {
		return CrawlRun.builder()
				.projectId(project.getId())
				.status(CrawlRunStatus.QUEUED)
				.runMode(mode)
				.configSnapshotJson(Map.of("targetBaseUrl", project.getTargetBaseUrl(),
						"excludedPaths", project.getExcludedPaths() == null ? List.of() : project.getExcludedPaths(),
						"roles", roles.stream().map(CrawlRun::roleSnapshot).toList()))
				.resultDir("")
				.requestedBy(userId)
				.build();
	}

	/** 비로그인은 직급 순서가 비어 있어 Map.of를 쓰지 못한다 */
	private static Map<String, Object> roleSnapshot(RoleAccounts r) {
		Map<String, Object> role = new LinkedHashMap<>();
		role.put("roleId", r.role().getId());
		role.put("displayName", r.role().getDisplayName());
		role.put("rankLevel", r.role().getRankLevel());
		role.put("isAnonymous", r.role().isAnonymous());
		role.put("accounts", r.accounts().stream()
				.map(a -> Map.of("accountId", a.getId(), "alias", a.getAlias())).toList());
		return role;
	}

	/** 폴더 이름에 실행 번호가 들어가 저장한 뒤에 부른다. DB를 새로 만들면 번호가 1부터 다시 시작하므로 시각도 붙인다 */
	public void assignResultDir(Path root) {
		String time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
		resultDir = root.resolve("run-" + id + "-" + time).toAbsolutePath().normalize().toString();
	}

	public void start() {
		status = CrawlRunStatus.RUNNING;
		startedAt = LocalDateTime.now();
	}

	public void updateProgress(Map<String, Object> progress) {
		progressJson = progress;
	}

	/** 엔진이 알아낸 사이트 유형과 기술 스택 (3.1.1, 3.1.2) */
	public void identifySite(SiteType type, Map<String, Object> techStack) {
		siteType = type;
		techStackJson = techStack;
	}

	public void done() {
		status = CrawlRunStatus.DONE;
		finishedAt = LocalDateTime.now();
	}

	public void fail(String reason) {
		status = CrawlRunStatus.FAILED;
		errorMessage = reason;
		finishedAt = LocalDateTime.now();
	}
}
