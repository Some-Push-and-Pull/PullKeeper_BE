package com.pullkeeper.view.service;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toSet;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.service.CrawlRunAccess;
import com.pullkeeper.view.dto.RunDiffResponse;
import com.pullkeeper.view.dto.RunDiffResponse.ChangedEndpoint;
import com.pullkeeper.view.entity.CollectSource;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.Screen;
import com.pullkeeper.view.repository.EndpointListRepository;
import com.pullkeeper.view.repository.EndpointListRepository.SourceRow;
import com.pullkeeper.view.repository.ScreenRepository;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 바로 앞에 성공한 실행과 비교해 새로 찾은 것과 없어진 것 (4.5.2). 저장하지 않고 부를 때마다 비교 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class RunDiffService {

	private static final Set<CollectSource> MANUAL_ONLY = Set.of(CollectSource.MANUAL);

	private final CrawlRunAccess runAccess;
	private final ScreenRepository screens;
	private final EndpointListRepository endpoints;

	public RunDiffResponse get(Long runId, Long userId) {
		CrawlRun run = runAccess.requireDone(runId, userId);
		return runAccess.findPreviousDone(run).map(base -> compare(base, run))
				.orElseGet(() -> RunDiffResponse.notCompared(null, false, false));
	}

	private RunDiffResponse compare(CrawlRun base, CrawlRun run) {
		boolean isModeChanged = base.getRunMode() != run.getRunMode();
		// 프로젝트의 주소는 나중에 바뀔 수 있어 실행 당시 설정으로 비교
		if (!Objects.equals(targetUrl(base), targetUrl(run))) {
			return RunDiffResponse.notCompared(base.getId(), true, isModeChanged);
		}
		List<String> oldScreens = findScreens(base.getId());
		List<String> newScreens = findScreens(run.getId());
		List<Endpoint> oldEndpoints = endpoints.findEndpoints(base.getId());
		List<Endpoint> newEndpoints = endpoints.findEndpoints(run.getId());
		return new RunDiffResponse(base.getId(), false, isModeChanged, subtract(newScreens, oldScreens),
				subtract(oldScreens, newScreens), subtractEndpoints(run.getId(), newEndpoints, oldEndpoints),
				subtractEndpoints(base.getId(), oldEndpoints, newEndpoints));
	}

	private static Object targetUrl(CrawlRun run) {
		return run.getConfigSnapshotJson().get("targetBaseUrl");
	}

	private List<String> findScreens(Long runId) {
		return screens.findByCrawlRunId(runId).stream().sorted(ScreenListService.ORDER).map(Screen::getRouteTemplate).toList();
	}

	private static List<String> subtract(List<String> from, List<String> other) {
		Set<String> known = new HashSet<>(other);
		return from.stream().filter(template -> !known.contains(template)).toList();
	}

	/** 상대 실행에 없는 API. 사람이 넣기만 한 API는 상대 실행에 있는지 볼 때는 쓰고, 결과에서는 뺌 */
	private List<ChangedEndpoint> subtractEndpoints(Long runId, List<Endpoint> from, List<Endpoint> other) {
		Set<ChangedEndpoint> known = other.stream().map(ChangedEndpoint::of).collect(toSet());
		Map<Long, Set<CollectSource>> sources = endpoints.findSources(runId).stream()
				.collect(groupingBy(SourceRow::endpointId, mapping(SourceRow::source, toSet())));
		return from.stream().filter(endpoint -> !MANUAL_ONLY.equals(sources.get(endpoint.getId())))
				.sorted(EndpointListService.ORDER).map(ChangedEndpoint::of)
				.filter(endpoint -> !known.contains(endpoint)).toList();
	}
}
