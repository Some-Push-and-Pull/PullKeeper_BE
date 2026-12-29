package com.pullkeeper.view.service;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.service.CrawlRunAccess;
import com.pullkeeper.view.dto.RunSummaryResponse;
import com.pullkeeper.view.entity.AccessResult;
import com.pullkeeper.view.entity.CollectSource;
import com.pullkeeper.view.entity.ScreenAccess;
import com.pullkeeper.view.entity.UnknownReason;
import com.pullkeeper.view.repository.RunSummaryRepository;
import com.pullkeeper.view.repository.RunSummaryRepository.EndpointCount;
import com.pullkeeper.view.repository.RunSummaryRepository.ScreenCount;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 화면 지도 상단의 요약과 역할별 호출 가능 API 수 (4.2.1) */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class RunSummaryService {

	/** 화면에 보여 주는 출처 순서 (4.4.6) */
	private static final List<CollectSource> SOURCE_ORDER = List.of(CollectSource.BROWSER, CollectSource.PROBE,
			CollectSource.API_DOC, CollectSource.MANUAL, CollectSource.KATANA);

	private final CrawlRunAccess runAccess;
	private final RunSummaryRepository summaries;

	public RunSummaryResponse get(Long runId, Long userId) {
		CrawlRun run = runAccess.requireDone(runId, userId);
		// 나중에 이름을 바꾸거나 숨긴 역할도 지난 실행에서는 그대로 보이도록 실행 당시 설정을 사용
		RunRoles runRoles = new RunRoles(run.getConfigSnapshotJson());
		List<RunRoles.Role> roles = runRoles.all().stream()
				.sorted(Comparator.comparingInt(RunRoles.Role::level)).toList();
		List<ScreenCount> screens = summaries.countScreensByAccess(runId);
		List<EndpointCount> endpoints = summaries.countEndpointsByResult(runId);
		return new RunSummaryResponse(roles.get(0).id(), (int) summaries.countScreens(runId),
				(int) summaries.countEndpoints(runId),
				summaries.findSources(runId).stream().sorted(Comparator.comparingInt(SOURCE_ORDER::indexOf)).toList(),
				roles.stream().map(role -> toRole(role, runRoles.displayName(role), screens, endpoints)).toList());
	}

	private static RunSummaryResponse.Role toRole(RunRoles.Role role, String displayName,
			List<ScreenCount> screens, List<EndpointCount> endpoints) {
		long entered = screens.stream()
				.filter(count -> count.roleId() == role.id() && count.access() == ScreenAccess.ENTERED)
				.mapToLong(ScreenCount::total).sum();
		List<EndpointCount> own = endpoints.stream().filter(count -> count.roleId() == role.id()).toList();
		// 판정이 하나도 없으면 로그인 실패로 볼 근거가 없음
		boolean loginFailed = !own.isEmpty()
				&& own.stream().allMatch(count -> count.unknownReason() == UnknownReason.LOGIN_FAILED);
		long allowed = own.stream().filter(count -> count.result() == AccessResult.ALLOWED)
				.mapToLong(EndpointCount::total).sum();
		return new RunSummaryResponse.Role(role.id(), displayName, (int) entered,
				loginFailed ? null : (Integer) (int) allowed, loginFailed);
	}
}
