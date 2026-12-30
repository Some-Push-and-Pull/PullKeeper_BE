package com.pullkeeper.view.service;

import com.pullkeeper.view.dto.EndpointComparisonResponse;
import com.pullkeeper.view.dto.EndpointComparisonResponse.Comparison;
import com.pullkeeper.view.dto.EndpointComparisonResponse.EmptyReason;
import com.pullkeeper.view.entity.Certainty;
import com.pullkeeper.view.entity.Exchange;
import com.pullkeeper.view.entity.ExchangeKind;
import com.pullkeeper.view.entity.ResourceOwner;
import com.pullkeeper.view.repository.ResourceOwnerRepository;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 같은 API를 본인과 다른 계정의 데이터로 부른 결과 비교 (4.4.5). 대상 웹에 요청을 새로 보내지 않음 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class EndpointComparisonService {

	private static final Set<ExchangeKind> KINDS = Set.of(ExchangeKind.CRAWLED, ExchangeKind.CROSS_REPLAY);

	private final EndpointExchanges exchanges;
	private final ResourceOwnerRepository owners;

	private record Owner(Long accountId, boolean isEstimated) {
	}

	/** 한 계정이 어떤 주인의 데이터로 부른 요청 하나 */
	private record Sent(Exchange exchange, Owner owner) {

		Long caller() {
			return exchange.getTargetAccountId();
		}

		boolean isMine() {
			return owner.accountId().equals(caller());
		}
	}

	public EndpointComparisonResponse get(Long endpointId, Long roleId, Long userId) {
		EndpointExchanges.Found found = exchanges.find(endpointId, roleId, userId);
		if (found.roles().accountCount() < 2) {
			return EndpointComparisonResponse.empty(EmptyReason.NO_OTHER_ACCOUNT);
		}
		List<Sent> chosen = chooseCaller(withOwners(endpointId, roleId, found.run().getId()));
		if (chosen.isEmpty()) {
			return EndpointComparisonResponse.empty(EmptyReason.NO_RECORD);
		}
		return new EndpointComparisonResponse(found.roles().alias(chosen.get(0).caller()), chosen.stream()
				.map(sent -> new Comparison(sent.owner().accountId(), found.roles().alias(sent.owner().accountId()),
						sent.isMine(), sent.owner().isEstimated(), exchanges.toCall(sent.exchange(), found)))
				.toList(), null);
	}

	/** 응답을 받았고 데이터의 주인을 아는 요청. 비로그인은 본인 데이터가 없어 제외. 순서는 VIEW-008과 같음 */
	private List<Sent> withOwners(Long endpointId, Long roleId, Long runId) {
		Map<Exchange, ResourceKey> keys = new HashMap<>();
		List<Exchange> sent = exchanges.sent(endpointId, roleId).stream()
				.filter(exchange -> KINDS.contains(exchange.getKind()) && exchange.getTargetAccountId() != null
						&& exchange.getStatusCode() != null && exchange.getBlockReason() == null).toList();
		sent.forEach(exchange -> ResourceKey.last(exchange.getUrl()).ifPresent(key -> keys.put(exchange, key)));
		if (keys.isEmpty()) {
			return List.of();
		}
		Set<String> types = keys.values().stream().map(ResourceKey::type).collect(Collectors.toSet());
		Map<ResourceKey, List<ResourceOwner>> saved = owners.findByCrawlRunIdAndResourceTypeIn(runId, types).stream()
				.collect(Collectors.groupingBy(owner -> new ResourceKey(owner.getResourceType(), owner.getResourceKey())));
		return sent.stream().filter(keys::containsKey)
				.flatMap(exchange -> findOwner(keys.get(exchange), saved).map(owner -> new Sent(exchange, owner)).stream())
				.toList();
	}

	/** 같은 번호가 없으면 한쪽에만 위 번호가 있는 것을 찾고, 하나뿐일 때만 사용 */
	private static Optional<Owner> findOwner(ResourceKey key, Map<ResourceKey, List<ResourceOwner>> saved) {
		if (saved.containsKey(key)) {
			return onlyOwner(saved.get(key));
		}
		List<ResourceKey> similar = saved.keySet().stream().filter(key::isSameExceptParent).toList();
		return similar.size() == 1 ? onlyOwner(saved.get(similar.get(0))) : Optional.empty();
	}

	/** 추정은 그 번호를 본 계정이 하나뿐일 때만 사용 */
	private static Optional<Owner> onlyOwner(List<ResourceOwner> rows) {
		List<ResourceOwner> confirmed = rows.stream().filter(row -> row.getCertainty() == Certainty.CONFIRMED).toList();
		List<Long> accounts = (confirmed.isEmpty() ? rows : confirmed).stream().map(ResourceOwner::getTargetAccountId)
				.distinct().toList();
		return accounts.size() == 1 ? Optional.of(new Owner(accounts.get(0), confirmed.isEmpty())) : Optional.empty();
	}

	/** 남의 데이터를 부른 계정 중 여러 주인의 데이터를 가장 많이 부른 계정. 같으면 번호가 작은 계정. 본인 데이터가 맨 앞 */
	private static List<Sent> chooseCaller(List<Sent> all) {
		Map<Long, List<Sent>> byCaller = all.stream()
				.collect(Collectors.groupingBy(Sent::caller, TreeMap::new, Collectors.toList()));
		List<Sent> chosen = List.of();
		for (List<Sent> sent : byCaller.values()) {
			// 주인마다 첫 번째 요청 하나
			List<Sent> perOwner = List.copyOf(sent.stream()
					.collect(Collectors.toMap(s -> s.owner().accountId(), s -> s, (first, next) -> first)).values());
			if (perOwner.size() > chosen.size() && !perOwner.stream().allMatch(Sent::isMine)) {
				chosen = perOwner;
			}
		}
		return chosen.stream().sorted(Comparator.comparing((Sent sent) -> !sent.isMine())
				.thenComparing(sent -> sent.owner().accountId())).toList();
	}
}
