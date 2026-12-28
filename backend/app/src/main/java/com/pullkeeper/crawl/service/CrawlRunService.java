package com.pullkeeper.crawl.service;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.crawl.CrawlErrorCode;
import com.pullkeeper.crawl.dto.CrawlRunListResponse;
import com.pullkeeper.crawl.dto.CrawlRunResponse;
import com.pullkeeper.crawl.dto.CrawlStartRequest;
import com.pullkeeper.crawl.dto.CrawlStartResponse;
import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.entity.CrawlRunStatus;
import com.pullkeeper.crawl.repository.CrawlRunRepository;
import com.pullkeeper.project.entity.Project;
import com.pullkeeper.project.entity.RunMode;
import com.pullkeeper.project.service.ProjectAccess;
import com.pullkeeper.project.service.TargetRoleReader;
import com.pullkeeper.project.service.TargetRoleReader.RoleAccounts;
import java.net.URI;
import java.util.Arrays;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 구조 파악 시작과 보기 (2.4.1, 2.4.4). 시작은 대기열에 한 줄 넣기만 하고, 실행은 CrawlWorker가 한다 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class CrawlRunService {

	private final CrawlRunRepository runs;
	private final ProjectAccess projectAccess;
	private final TargetRoleReader roleReader;
	private final CrawlerProperties properties;

	@Transactional
	public CrawlStartResponse start(Long projectId, CrawlStartRequest request, Long userId) {
		// 프로젝트 줄을 잠가 동시에 두 번 눌러도 하나만 들어간다. 잠그기 전에 다른 것을 조회하면 옛 상태를 보게 되므로 맨 먼저 부른다
		Project project = projectAccess.requireOwnedForUpdate(projectId, userId);
		RunMode mode = parseMode(request.mode());
		// 두 모드 모두 확인한다. 화면에서 확인창을 건너뛰어도 여기서 막힌다 (2.4.4)
		if (request.confirmedTargetUrl() == null
				|| !request.confirmedTargetUrl().strip().replaceAll("/+$", "").equals(project.getTargetBaseUrl())) {
			throw new BusinessException(CrawlErrorCode.TARGET_NOT_CONFIRMED);
		}
		String host = URI.create(project.getTargetBaseUrl()).getHost();
		if (properties.runnableHosts().stream().noneMatch(h -> h.equalsIgnoreCase(host))) {
			throw new BusinessException(CrawlErrorCode.TARGET_NOT_RUNNABLE, "host=" + host);
		}
		List<RoleAccounts> roles = roleReader.activeRoles(projectId);
		List<RoleAccounts> loginRoles = roles.stream().filter(r -> !r.role().isAnonymous()).toList();
		if (loginRoles.isEmpty() || loginRoles.stream().anyMatch(r -> r.accounts().isEmpty())) {
			throw new BusinessException(CrawlErrorCode.ACCOUNT_REQUIRED);
		}
		if (runs.existsByProjectIdAndStatusIn(projectId, List.of(CrawlRunStatus.QUEUED, CrawlRunStatus.RUNNING))) {
			throw new BusinessException(CrawlErrorCode.RUN_ALREADY_ACTIVE);
		}
		CrawlRun run = runs.save(CrawlRun.queued(project, roles, mode, userId));
		run.assignResultDir(properties.resultRoot());
		return new CrawlStartResponse(run.getId(), run.getStatus(), run.getCreatedAt());
	}

	/** 프로젝트는 만든 회원만 쓰므로 실행을 요청한 회원도 늘 나다 */
	public CrawlRunListResponse list(Long projectId, User me) {
		projectAccess.requireOwned(projectId, me.getId());
		return new CrawlRunListResponse(runs.findAllWithTotals(projectId).stream()
				.map(row -> CrawlRunListResponse.Item.of(row, me.getLoginId()))
				.toList());
	}

	public CrawlRunResponse get(Long runId, Long userId) {
		CrawlRun run = runs.findOwned(runId, userId)
				.orElseThrow(() -> new BusinessException(CrawlErrorCode.RUN_NOT_FOUND, "runId=" + runId));
		Integer position = run.getStatus() == CrawlRunStatus.QUEUED
				? runs.countByStatusAndIdLessThan(CrawlRunStatus.QUEUED, runId) : null;
		return CrawlRunResponse.of(run, position);
	}

	private static RunMode parseMode(String mode) {
		return Arrays.stream(RunMode.values()).filter(m -> m.name().equals(mode)).findFirst()
				.orElseThrow(() -> new BusinessException(CrawlErrorCode.INVALID_MODE));
	}
}
