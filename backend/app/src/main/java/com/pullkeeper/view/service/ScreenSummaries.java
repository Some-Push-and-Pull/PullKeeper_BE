package com.pullkeeper.view.service;

import com.pullkeeper.view.dto.ScreenListResponse.View;
import com.pullkeeper.view.entity.AccessResult;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.EndpointRoleAccess;
import com.pullkeeper.view.entity.Exchange;
import com.pullkeeper.view.entity.ScreenEndpoint;
import com.pullkeeper.view.entity.ScreenRoleView;
import com.pullkeeper.view.entity.TriggerKind;
import com.pullkeeper.view.repository.EndpointRepository;
import com.pullkeeper.view.repository.EndpointRoleAccessRepository;
import com.pullkeeper.view.repository.ExchangeRepository;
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

	/** 화면을 열 때 나간 요청 하나의 결과. NOT_SENT는 막아서 보내지 않았거나 결과를 모르는 요청 */
	private enum Outcome {
		FAILED,
		NOT_FAILED,
		NOT_SENT
	}

	private final ScreenRoleViewRepository screenRoleViews;
	private final ScreenEndpointRepository screenEndpoints;
	private final EndpointRoleAccessRepository endpointRoleAccesses;
	private final EndpointRepository endpoints;
	private final ExchangeRepository exchanges;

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
		// 화면을 열 때 나간 요청. 여러 화면에서 반복되는 공통 요청은 제외
		Map<Long, List<ScreenEndpoint>> entries = links.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
				e -> e.getValue().stream().filter(link -> link.getTriggerKind() == TriggerKind.ENTRY
						&& !commonIds.contains(link.getEndpointId())).toList()));
		Map<Long, Exchange> sent = exchanges.findAllById(entries.values().stream().flatMap(List::stream)
				.map(ScreenEndpoint::getExchangeId).filter(Objects::nonNull).collect(Collectors.toSet())).stream()
				.collect(Collectors.toMap(Exchange::getId, Function.identity()));
		Map<Long, Summary> summaries = new HashMap<>();
		for (Long screenId : screenIds) {
			List<ScreenEndpoint> called = links.getOrDefault(screenId, List.of());
			summaries.put(screenId, new Summary(called, rows.getOrDefault(screenId, List.of()).stream()
					.map(row -> new RoleView(row, toView(row, called, accesses,
							allFailed(entries.getOrDefault(screenId, List.of()), row.getTargetRoleId(), sent, accesses))))
					.toList()));
		}
		return summaries;
	}

	private static View toView(ScreenRoleView row, List<ScreenEndpoint> called,
			Map<EndpointRoleAccess.Key, EndpointRoleAccess> accesses, boolean allFailed) {
		Long roleId = row.getTargetRoleId();
		long allowed = called.stream().map(ScreenEndpoint::getEndpointId).distinct()
				.map(id -> accesses.get(new EndpointRoleAccess.Key(id, roleId)))
				.filter(access -> access != null && access.getResult() == AccessResult.ALLOWED).count();
		return new View(roleId, row.getAccess(), row.isEstimated(), row.getUnknownReason(), (int) allowed, allFailed,
				row.getCaptureFileKey() != null);
	}

	/** 보낸 요청이 하나 이상이고 모두 실패했을 때만 true. 401과 403은 실패가 아니라 하나라도 있으면 false */
	private static boolean allFailed(List<ScreenEndpoint> entries, Long roleId, Map<Long, Exchange> sent,
			Map<EndpointRoleAccess.Key, EndpointRoleAccess> accesses) {
		Set<Outcome> outcomes = entries.stream().filter(link -> link.getTargetRoleId().equals(roleId))
				.map(link -> outcome(sent.get(link.getExchangeId()),
						accesses.get(new EndpointRoleAccess.Key(link.getEndpointId(), roleId))))
				.filter(outcome -> outcome != Outcome.NOT_SENT).collect(Collectors.toSet());
		return outcomes.equals(Set.of(Outcome.FAILED));
	}

	/** 요청과 응답은 API와 역할마다 일부만 저장하므로, 저장한 요청이 없으면 그 역할의 권한 판정으로 대신함 */
	private static Outcome outcome(Exchange exchange, EndpointRoleAccess access) {
		if (exchange != null) {
			if (exchange.getBlockReason() != null) {
				return Outcome.NOT_SENT;
			}
			Integer status = exchange.getStatusCode();
			return status == null || status >= 400 && status != 401 && status != 403 ? Outcome.FAILED : Outcome.NOT_FAILED;
		}
		if (access == null) {
			return Outcome.NOT_SENT;
		}
		if (access.getUnknownReason() == null) {
			return Outcome.NOT_FAILED;
		}
		return switch (access.getUnknownReason()) {
			case BAD_VALUE, NOT_FOUND, SERVER_ERROR -> Outcome.FAILED;
			case NOT_SENT, LOGIN_FAILED -> Outcome.NOT_SENT;
		};
	}
}
