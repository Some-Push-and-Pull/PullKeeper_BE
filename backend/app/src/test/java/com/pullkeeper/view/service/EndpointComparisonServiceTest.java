package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.common.exception.ErrorCode;
import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.service.CrawlRunAccess;
import com.pullkeeper.project.ProjectErrorCode;
import com.pullkeeper.project.repository.TargetRoleRepository;
import com.pullkeeper.view.ViewErrorCode;
import com.pullkeeper.view.dto.EndpointComparisonResponse;
import com.pullkeeper.view.dto.EndpointComparisonResponse.Comparison;
import com.pullkeeper.view.dto.EndpointComparisonResponse.EmptyReason;
import com.pullkeeper.view.entity.BlockReason;
import com.pullkeeper.view.entity.Certainty;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.Exchange;
import com.pullkeeper.view.entity.ExchangeKind;
import com.pullkeeper.view.entity.ResourceOwner;
import com.pullkeeper.view.repository.EndpointRepository;
import com.pullkeeper.view.repository.ExchangeRepository;
import com.pullkeeper.view.repository.ResourceOwnerRepository;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 스프링과 DB 없이 데이터의 주인 찾기, 부른 계정 고르기, 순서만 확인 (4.4.5) */
class EndpointComparisonServiceTest {

	private static final Long API = 501L;
	private static final Long RUN = 11L;
	private static final Long PROJECT = 3L;
	private static final Long ME = 1L;
	private static final Long STAFF = 7L;
	private static final Long ANONYMOUS = 8L;
	/** 사원 A, 사원 B, 관리자 */
	private static final Long A = 21L;
	private static final Long B = 22L;
	private static final Long ADMIN = 20L;

	private final CrawlRunAccess runAccess = mock(CrawlRunAccess.class);
	private final EndpointRepository endpoints = mock(EndpointRepository.class);
	private final TargetRoleRepository roles = mock(TargetRoleRepository.class);
	private final ExchangeRepository exchanges = mock(ExchangeRepository.class);
	private final ExchangeBodies bodies = mock(ExchangeBodies.class);
	private final ResourceOwnerRepository owners = mock(ResourceOwnerRepository.class);
	private final EndpointComparisonService service = new EndpointComparisonService(
			new EndpointExchanges(runAccess, endpoints, roles, exchanges, bodies), owners);
	private long nextId = 1;

	@BeforeEach
	void setUp() {
		when(endpoints.findById(API)).thenReturn(Optional.of(Endpoint.builder().id(API).crawlRunId(RUN).build()));
		when(roles.existsByIdAndProjectId(STAFF, PROJECT)).thenReturn(true);
		when(roles.existsByIdAndProjectId(ANONYMOUS, PROJECT)).thenReturn(true);
		givenAccounts(Map.of("accountId", 21, "alias", "사원 A"), Map.of("accountId", 22, "alias", "사원 B"),
				Map.of("accountId", 20, "alias", "관리자"));
	}

	@SafeVarargs
	private void givenAccounts(Map<String, Object>... accounts) {
		when(runAccess.findOwned(RUN, ME)).thenReturn(Optional.of(CrawlRun.builder().id(RUN).projectId(PROJECT)
				.resultDir("/results/run-11").configSnapshotJson(Map.of("roles", List.of(
						Map.of("roleId", 7, "rankLevel", 2, "displayName", "사원", "isAnonymous", false,
								"accounts", List.of(accounts)),
						Map.of("roleId", 8, "displayName", "비로그인", "isAnonymous", true, "accounts", List.of())))).build()));
	}

	private Exchange.ExchangeBuilder call(Long caller, String path, Integer status) {
		return Exchange.builder().id(nextId++).endpointId(API).targetRoleId(STAFF).targetAccountId(caller)
				.kind(ExchangeKind.CROSS_REPLAY).url("http://target.test:8080/api" + path).reqHeadersJson(Map.of())
				.statusCode(status).recordedAt(LocalDateTime.of(2026, 12, 28, 12, 0));
	}

	private void givenCalls(Exchange.ExchangeBuilder... calls) {
		when(exchanges.findByEndpointIdAndTargetRoleId(API, STAFF))
				.thenReturn(Arrays.stream(calls).map(Exchange.ExchangeBuilder::build).toList());
	}

	private static ResourceOwner owner(String type, String key, Long account, Certainty certainty) {
		return ResourceOwner.builder().crawlRunId(RUN).resourceType(type).resourceKey(key).targetAccountId(account)
				.certainty(certainty).build();
	}

	private static ResourceOwner made(String type, String key, Long account) {
		return owner(type, key, account, Certainty.CONFIRMED);
	}

	private void givenOwners(ResourceOwner... saved) {
		when(owners.findByCrawlRunIdAndResourceTypeIn(eq(RUN), any())).thenAnswer(call -> Arrays.stream(saved)
				.filter(owner -> call.<Collection<String>>getArgument(1).contains(owner.getResourceType())).toList());
	}

	private EndpointComparisonResponse compare() {
		return service.get(API, STAFF, ME);
	}

	private void assertEmpty(EmptyReason reason) {
		assertThat(compare()).isEqualTo(new EndpointComparisonResponse(null, List.of(), reason));
	}

	@Test
	@DisplayName("본인 데이터가 맨 앞이고 나머지는 계정 번호 순이다. 받은 응답을 그대로 준다")
	void compares() {
		givenCalls(call(B, "/documents/1", 200), call(B, "/documents/2", 403), call(B, "/documents/3", 404).resBodyFileKey("r3"));
		givenOwners(made("document", "1", A), made("document", "2", B), made("document", "3", ADMIN));
		when(bodies.read("/results/run-11", "r3", 3L)).thenReturn("{\"message\":\"no\"}");

		EndpointComparisonResponse result = compare();
		assertThat(result.callerAlias()).isEqualTo("사원 B");
		assertThat(result.emptyReason()).isNull();
		assertThat(result.comparisons()).extracting(Comparison::ownerAccountId, Comparison::ownerAlias, Comparison::isMine,
						c -> c.exchange().statusCode(), c -> c.exchange().url())
				.containsExactly(
						tuple(B, "사원 B", true, 403, "http://target.test:8080/api/documents/2"),
						tuple(ADMIN, "관리자", false, 404, "http://target.test:8080/api/documents/3"),
						tuple(A, "사원 A", false, 200, "http://target.test:8080/api/documents/1"));
		assertThat(result.comparisons().get(1).exchange().resBody()).isEqualTo("{\"message\":\"no\"}");
	}

	@Test
	@DisplayName("추정한 주인은 본 계정이 하나뿐일 때만 쓰고 추정이라고 표시한다. 둘이면 쓰지 않는다")
	void estimated() {
		givenCalls(call(A, "/documents/1", 200), call(A, "/documents/2", 200), call(A, "/documents/3", 200));
		givenOwners(made("document", "1", A), owner("document", "2", B, Certainty.ESTIMATED),
				owner("document", "3", ADMIN, Certainty.ESTIMATED), owner("document", "3", B, Certainty.ESTIMATED));
		assertThat(compare().comparisons()).extracting(Comparison::ownerAccountId, Comparison::isEstimated)
				.containsExactly(tuple(A, false), tuple(B, true));
	}

	@Test
	@DisplayName("위 번호가 다르면 마지막 번호가 같아도 다른 데이터다")
	void nestedNumbers() {
		givenCalls(call(A, "/orders/1024/items/1", 200), call(A, "/orders/2048/items/1", 403));
		givenOwners(made("item", "order/1024/1", A), made("item", "order/2048/1", B));
		assertThat(compare().comparisons()).extracting(Comparison::ownerAccountId, c -> c.exchange().statusCode())
				.containsExactly(tuple(A, 200), tuple(B, 403));
	}

	@Test
	@DisplayName("한쪽에만 위 번호가 있으면 하나뿐일 때만 주인으로 쓰고, 둘 이상이면 모르는 것으로 둔다")
	void parentOnOneSide() {
		givenCalls(call(A, "/comments/9", 200));
		givenOwners(made("comment", "post/1/9", B));
		assertThat(compare().comparisons()).extracting(Comparison::ownerAccountId).containsExactly(B);

		givenOwners(made("comment", "post/1/9", B), made("comment", "post/2/9", ADMIN));
		assertEmpty(EmptyReason.NO_RECORD);

		givenCalls(call(A, "/posts/1/comments/9", 200));
		givenOwners(made("comment", "9", B));
		assertThat(compare().comparisons()).extracting(Comparison::ownerAccountId).containsExactly(B);
	}

	@Test
	@DisplayName("똑같은 번호가 있으면 그것만 본다. 주인을 가릴 수 없어도 비슷한 번호를 찾지 않는다")
	void exactFirst() {
		givenCalls(call(A, "/comments/9", 200));
		givenOwners(owner("comment", "9", ADMIN, Certainty.ESTIMATED), owner("comment", "9", A, Certainty.ESTIMATED),
				made("comment", "post/1/9", B));
		assertEmpty(EmptyReason.NO_RECORD);
	}

	@Test
	@DisplayName("여러 주인의 데이터를 가장 많이 부른 계정을 고르고, 같으면 번호가 작은 계정이다")
	void choosesCaller() {
		givenOwners(made("document", "1", A), made("document", "2", B), made("document", "3", ADMIN));
		givenCalls(call(A, "/documents/1", 200), call(A, "/documents/2", 200), call(B, "/documents/1", 200),
				call(B, "/documents/2", 200), call(B, "/documents/3", 200));
		assertThat(compare().callerAlias()).isEqualTo("사원 B");

		givenCalls(call(B, "/documents/1", 200), call(B, "/documents/2", 200), call(A, "/documents/1", 200),
				call(A, "/documents/2", 200));
		assertThat(compare().callerAlias()).isEqualTo("사원 A");
	}

	@Test
	@DisplayName("본인 데이터만 부른 계정보다 남의 데이터를 부른 계정을 고른다")
	void prefersCallerWithOthers() {
		givenCalls(call(A, "/documents/1", 200), call(B, "/documents/1", 403));
		givenOwners(made("document", "1", A));
		EndpointComparisonResponse result = compare();
		assertThat(result.callerAlias()).isEqualTo("사원 B");
		assertThat(result.comparisons()).extracting(Comparison::ownerAccountId, Comparison::isMine)
				.containsExactly(tuple(A, false));
	}

	@Test
	@DisplayName("주인마다 요청 하나이고, 고르는 순서는 API 상세와 같다")
	void onePerOwner() {
		givenCalls(call(A, "/documents/1", 200), call(A, "/documents/1", 500).kind(ExchangeKind.CRAWLED),
				call(A, "/documents/1", 200).kind(ExchangeKind.CRAWLED), call(A, "/documents/2", 403));
		givenOwners(made("document", "1", A), made("document", "2", B));
		assertThat(compare().comparisons()).extracting(c -> c.exchange().exchangeId()).containsExactly(3L, 4L);
	}

	@Test
	@DisplayName("막은 요청, 탐침, 응답을 받지 못한 요청은 비교하지 않는다")
	void skips() {
		givenCalls(call(A, "/documents/1", 200), call(A, "/documents/2", null).blockReason(BlockReason.SAFE_MODE),
				call(A, "/documents/2", 200).kind(ExchangeKind.PROBE), call(A, "/documents/2", null));
		givenOwners(made("document", "1", A), made("document", "2", B));
		assertEmpty(EmptyReason.NO_RECORD);
	}

	@Test
	@DisplayName("다른 주인의 데이터가 없거나, 주소에 번호가 없거나, 주인을 모르면 NO_RECORD다")
	void noRecord() {
		givenOwners(made("document", "1", A));
		givenCalls(call(A, "/documents/1", 200));
		assertEmpty(EmptyReason.NO_RECORD);
		givenCalls(call(A, "/documents", 200), call(A, "/users/me", 200));
		assertEmpty(EmptyReason.NO_RECORD);
		givenCalls(call(A, "/documents/99", 200));
		assertEmpty(EmptyReason.NO_RECORD);
		givenCalls();
		assertEmpty(EmptyReason.NO_RECORD);
	}

	@Test
	@DisplayName("테스트 계정이 하나뿐이면 NO_OTHER_ACCOUNT다")
	void oneAccount() {
		givenAccounts(Map.of("accountId", 21, "alias", "사원 A"));
		givenCalls(call(A, "/documents/1", 200));
		givenOwners(made("document", "1", A));
		assertEmpty(EmptyReason.NO_OTHER_ACCOUNT);
	}

	@Test
	@DisplayName("비로그인은 본인 데이터가 없어 빈 배열이다")
	void anonymous() {
		when(exchanges.findByEndpointIdAndTargetRoleId(API, ANONYMOUS))
				.thenReturn(List.of(call(null, "/documents/1", 401).targetRoleId(ANONYMOUS).build()));
		givenOwners(made("document", "1", A));
		assertThat(service.get(API, ANONYMOUS, ME)).isEqualTo(EndpointComparisonResponse.empty(EmptyReason.NO_RECORD));
	}

	@Test
	@DisplayName("없는 API와 남의 API, 다른 프로젝트의 역할은 404이고, 요청과 주인을 조회하지 않는다")
	void rejects() {
		assertCode(() -> service.get(999L, STAFF, ME), ViewErrorCode.ENDPOINT_NOT_FOUND);
		assertCode(() -> service.get(API, STAFF, 2L), ViewErrorCode.ENDPOINT_NOT_FOUND);
		assertCode(() -> service.get(API, 99L, ME), ProjectErrorCode.ROLE_NOT_FOUND);
		verifyNoInteractions(exchanges, bodies, owners);
	}

	private static void assertCode(ThrowingCallable call, ErrorCode code) {
		assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
				e -> assertThat(e.getErrorCode()).isEqualTo(code));
	}
}
