package com.pullkeeper.view.service;

import com.pullkeeper.view.dto.ScreenListResponse.View;
import com.pullkeeper.view.entity.AccessResult;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.EndpointRoleAccess;
import com.pullkeeper.view.entity.ScreenEndpoint;
import com.pullkeeper.view.entity.ScreenRoleView;
import com.pullkeeper.view.entity.TriggerKind;
import com.pullkeeper.view.repository.EndpointRepository;
import com.pullkeeper.view.repository.EndpointRoleAccessRepository;
import com.pullkeeper.view.repository.ScreenEndpointRepository;
import com.pullkeeper.view.repository.ScreenRoleViewRepository;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 화면마다 부른 API와 역할별 값 계산 (4.1.1, 4.2.2). 목록과 상세의 숫자가 같도록 함께 사용 */
@Component
@RequiredArgsConstructor
class ScreenSummaries {

	private final ScreenRoleViewRepository screenRoleViews;
	private final ScreenEndpointRepository screenEndpoints;
	private final EndpointRoleAccessRepository endpointRoleAccesses;
	private final EndpointRepository endpoints;

	/** row는 저장된 진입 결과, view는 응답에 넣을 값 */
	record RoleView(ScreenRoleView row, View view) {
	}

	/** links는 이 화면이 부른 API 기록. 역할과 계기마다 한 줄이라 API 번호가 겹칠 수 있음 */
	record Summary(List<ScreenEndpoint> links, List<RoleView> roles) {

		Set<Long> endpointIds() {
			return links.stream().map(ScreenEndpoint::getEndpointId).collect(Collectors.toSet());
		}
	}

	/** 화면마다 따로 조회하지 않고 테이블마다 한 번씩만 조회 */
	Map<Long, Summary> load(Collection<Long> screenIds) {
		Map<Long, List<ScreenRoleView>> rows = screenRoleViews.findByScreenIdInOrderByTargetRoleId(screenIds).stream()
				.collect(Collectors.groupingBy(ScreenRoleView::getScreenId));
		Map<Long, List<ScreenEndpoint>> links = screenEndpoints.findByScreenIdIn(screenIds).stream()
				.collect(Collectors.groupingBy(ScreenEndpoint::getScreenId));
		Set<Long> endpointIds = links.values().stream().flatMap(List::stream).map(ScreenEndpoint::getEndpointId)
				.collect(Collectors.toSet());
		Map<EndpointRoleAccess.Key, EndpointRoleAccess> accesses = endpointRoleAccesses.findByEndpointIdIn(endpointIds).stream()
				.collect(Collectors.toMap(a -> new EndpointRoleAccess.Key(a.getEndpointId(), a.getTargetRoleId()),
						Function.identity()));
		Set<Long> commonIds = endpoints.findAllById(endpointIds).stream().filter(Endpoint::isCommon).map(Endpoint::getId)
				.collect(Collectors.toSet());
		Map<Long, Summary> summaries = new HashMap<>();
		for (Long screenId : screenIds) {
			List<ScreenEndpoint> called = links.getOrDefault(screenId, List.of());
			summaries.put(screenId, new Summary(called, rows.getOrDefault(screenId, List.of()).stream()
					.map(row -> new RoleView(row, toView(row, called, accesses, commonIds))).toList()));
		}
		return summaries;
	}

	private static View toView(ScreenRoleView row, List<ScreenEndpoint> called,
			Map<EndpointRoleAccess.Key, EndpointRoleAccess> accesses, Set<Long> commonIds) {
		Long roleId = row.getTargetRoleId();
		long allowed = called.stream().map(ScreenEndpoint::getEndpointId).distinct()
				.map(id -> accesses.get(new EndpointRoleAccess.Key(id, roleId)))
				.filter(access -> access != null && access.getResult() == AccessResult.ALLOWED).count();
		// 화면을 열 때 이 역할이 보낸 요청의 응답 코드. 공통 요청과 보내지 않은 요청은 제외
		List<Integer> onEntry = called.stream()
				.filter(link -> link.getTargetRoleId().equals(roleId) && link.getTriggerKind() == TriggerKind.ENTRY
						&& !commonIds.contains(link.getEndpointId()))
				.map(ScreenEndpoint::getStatusCode).filter(Objects::nonNull).toList();
		boolean allFailed = !onEntry.isEmpty() && onEntry.stream().allMatch(ScreenSummaries::isFailed);
		return new View(roleId, row.getAccess(), row.isEstimated(), row.getUnknownReason(), (int) allowed, allFailed,
				row.getCaptureFileKey() != null);
	}

	/** 400번대, 500번대와 응답 없음(0). 401과 403은 권한이 없는 것이라 실패로 세지 않음 */
	private static boolean isFailed(int status) {
		return status == 0 || status >= 400 && status != 401 && status != 403;
	}
}
