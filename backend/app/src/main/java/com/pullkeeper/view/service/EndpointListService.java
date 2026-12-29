package com.pullkeeper.view.service;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toMap;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.service.CrawlRunAccess;
import com.pullkeeper.view.dto.EndpointListResponse;
import com.pullkeeper.view.dto.EndpointListResponse.RecordState;
import com.pullkeeper.view.entity.AccessResult;
import com.pullkeeper.view.entity.CollectSource;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.EndpointRoleAccess;
import com.pullkeeper.view.entity.ParamLocation;
import com.pullkeeper.view.entity.Suspicion;
import com.pullkeeper.view.entity.UnknownReason;
import com.pullkeeper.view.repository.EndpointListRepository;
import com.pullkeeper.view.repository.EndpointListRepository.ExchangeCount;
import com.pullkeeper.view.repository.EndpointListRepository.ParamRow;
import com.pullkeeper.view.repository.EndpointListRepository.ScreenRow;
import com.pullkeeper.view.repository.EndpointListRepository.SourceRow;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 실행에서 찾은 모든 API와 역할별 호출 가능 여부 (4.2.3, 4.4.1) */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class EndpointListService {

	/** DB는 ~와 /를 글자보다 앞에 두어 순서가 달라지므로 자바에서 정렬 */
	private static final Comparator<Endpoint> ORDER =
			Comparator.comparing(Endpoint::getSortKey).thenComparing(Endpoint::getId);

	/** 화면에 보여 주는 출처 순서 (4.4.6). VIEW-001과 같은 순서 */
	private static final List<CollectSource> SOURCE_ORDER = List.of(CollectSource.BROWSER, CollectSource.PROBE,
			CollectSource.API_DOC, CollectSource.MANUAL, CollectSource.KATANA);

	/** 로그인에 쓰는 헤더. 소문자로 비교 */
	private static final Set<String> LOGIN_HEADERS = Set.of("authorization", "cookie", "x-auth-token", "x-access-token",
			"x-csrf-token", "x-xsrf-token", "x-csrftoken");

	private final CrawlRunAccess runAccess;
	private final EndpointListRepository repository;

	/** API마다 따로 조회하지 않고 테이블마다 한 번씩만 조회해 합침 */
	public EndpointListResponse list(Long runId, Long userId) {
		CrawlRun run = runAccess.requireDone(runId, userId);
		// 나중에 숨기거나 순서를 바꾼 역할도 지난 실행에서는 그대로 보이도록 실행 당시 설정을 사용
		List<Long> roleIds = new RunRoles(run.getConfigSnapshotJson()).all().stream()
				.sorted(Comparator.comparingInt(RunRoles.Role::level)).map(RunRoles.Role::id).toList();
		Map<EndpointRoleAccess.Key, EndpointRoleAccess> accesses = repository.findAccesses(runId).stream()
				.collect(toMap(a -> new EndpointRoleAccess.Key(a.getEndpointId(), a.getTargetRoleId()), Function.identity()));
		Map<Long, List<SourceRow>> sources = repository.findSources(runId).stream().collect(groupingBy(SourceRow::endpointId));
		Map<Long, List<ParamRow>> params = repository.findParams(runId).stream().collect(groupingBy(ParamRow::endpointId));
		Map<Long, List<ScreenRow>> screens = repository.findScreens(runId).stream().collect(groupingBy(ScreenRow::endpointId));
		Map<Long, Long> answered = repository.countExchanges(runId).stream()
				.collect(toMap(ExchangeCount::endpointId, ExchangeCount::answered));
		return new EndpointListResponse(repository.findEndpoints(runId).stream().sorted(ORDER).map(endpoint -> {
			Long id = endpoint.getId();
			return new EndpointListResponse.Item(id, endpoint.getMethod(), endpoint.getHost(), endpoint.getPathTemplate(),
					endpoint.getFolderPath(), endpoint.getSortKey(), endpoint.isCommon(), recordState(answered.get(id)),
					sources.getOrDefault(id, List.of()).stream().map(SourceRow::source)
							.sorted(Comparator.comparingInt(SOURCE_ORDER::indexOf)).toList(),
					params.getOrDefault(id, List.of()).stream().filter(param -> !isLogin(param)).map(ParamRow::name)
							.distinct().toList(),
					screens.getOrDefault(id, List.of()).stream().map(ScreenRow::screenId).toList(),
					roleIds.stream().map(roleId -> toAccess(roleId, accesses.get(new EndpointRoleAccess.Key(id, roleId))))
							.toList());
		}).toList());
	}

	/** 저장된 판정을 그대로 전달. 판정이 없는 칸은 허용으로 보이지 않게 미확인으로 표시 (3.7.3) */
	private static EndpointListResponse.Access toAccess(Long roleId, EndpointRoleAccess access) {
		if (access == null) {
			return new EndpointListResponse.Access(roleId, AccessResult.UNKNOWN, UnknownReason.NOT_SENT, Suspicion.NONE);
		}
		return new EndpointListResponse.Access(roleId, access.getResult(), access.getUnknownReason(), access.getSuspicion());
	}

	/** answered가 null이면 요청 기록이 없는 API. 막았거나 응답을 못 받은 요청만 있으면 요청만 있음 */
	private static RecordState recordState(Long answered) {
		if (answered == null) {
			return RecordState.ADDRESS_ONLY;
		}
		return answered > 0 ? RecordState.FULL : RecordState.REQUEST_ONLY;
	}

	/** 어떤 쿠키가 로그인용인지 이름만으로는 알 수 없어 쿠키는 모두 제외 */
	private static boolean isLogin(ParamRow param) {
		return param.location() == ParamLocation.COOKIE || param.location() == ParamLocation.HEADER
				&& LOGIN_HEADERS.contains(param.name().toLowerCase(Locale.ROOT));
	}
}
