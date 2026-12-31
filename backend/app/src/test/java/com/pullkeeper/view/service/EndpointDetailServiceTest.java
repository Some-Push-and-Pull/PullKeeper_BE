package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
import com.pullkeeper.view.dto.EndpointDetailResponse;
import com.pullkeeper.view.dto.EndpointDetailResponse.Call;
import com.pullkeeper.view.dto.EndpointDetailResponse.Param;
import com.pullkeeper.view.dto.EndpointListResponse.Access;
import com.pullkeeper.view.entity.AccessResult;
import com.pullkeeper.view.entity.BlockReason;
import com.pullkeeper.view.entity.BodyType;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.EndpointParam;
import com.pullkeeper.view.entity.EndpointRoleAccess;
import com.pullkeeper.view.entity.Exchange;
import com.pullkeeper.view.entity.ExchangeKind;
import com.pullkeeper.view.entity.ParamLocation;
import com.pullkeeper.view.entity.Suspicion;
import com.pullkeeper.view.entity.UnknownReason;
import com.pullkeeper.view.repository.EndpointParamRepository;
import com.pullkeeper.view.repository.EndpointRepository;
import com.pullkeeper.view.repository.EndpointRoleAccessRepository;
import com.pullkeeper.view.repository.ExchangeRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 스프링과 DB 없이 API 상세의 순서, 판정, 저장된 값 전달만 확인 (4.4.2 ~ 4.4.4) */
class EndpointDetailServiceTest {

	private static final Long API = 501L;
	private static final Long RUN = 11L;
	private static final Long PROJECT = 3L;
	private static final Long ME = 1L;
	private static final Long STAFF = 7L;
	private static final Long ANONYMOUS = 8L;
	private static final LocalDateTime NOON = LocalDateTime.of(2026, 12, 28, 12, 0);

	private final CrawlRunAccess runAccess = mock(CrawlRunAccess.class);
	private final EndpointRepository endpoints = mock(EndpointRepository.class);
	private final TargetRoleRepository roles = mock(TargetRoleRepository.class);
	private final EndpointParamRepository params = mock(EndpointParamRepository.class);
	private final EndpointRoleAccessRepository accesses = mock(EndpointRoleAccessRepository.class);
	private final ExchangeRepository exchanges = mock(ExchangeRepository.class);
	private final ExchangeBodies bodies = mock(ExchangeBodies.class);
	private final EndpointDetailService service = new EndpointDetailService(
			new EndpointExchanges(runAccess, endpoints, roles, exchanges, bodies), params, accesses);

	@BeforeEach
	void setUp() {
		when(endpoints.findById(API)).thenReturn(Optional.of(Endpoint.builder().id(API).crawlRunId(RUN).method("GET")
				.host("target.test:8080").pathTemplate("/api/documents/{id}").build()));
		when(runAccess.findOwned(RUN, ME)).thenReturn(Optional.of(CrawlRun.builder().id(RUN).projectId(PROJECT)
				.resultDir("/results/run-11").configSnapshotJson(Map.of("roles", List.of(
						Map.of("roleId", 7, "rankLevel", 2, "displayName", "사원", "isAnonymous", false,
								"accounts", List.of(Map.of("accountId", 21, "alias", "사원 A"))),
						Map.of("roleId", 8, "displayName", "비로그인", "isAnonymous", true, "accounts", List.of())))).build()));
		when(roles.existsByIdAndProjectId(STAFF, PROJECT)).thenReturn(true);
		when(roles.existsByIdAndProjectId(ANONYMOUS, PROJECT)).thenReturn(true);
	}

	private static Exchange.ExchangeBuilder exchange(long id, ExchangeKind kind, Integer status, int minute) {
		return Exchange.builder().id(id).endpointId(API).targetRoleId(STAFF).targetAccountId(21L).kind(kind)
				.url("http://target.test:8080/api/documents/3").reqHeadersJson(Map.of()).reqBodyType(BodyType.NONE)
				.statusCode(status).recordedAt(NOON.plusMinutes(minute));
	}

	private void givenExchanges(Exchange... saved) {
		when(exchanges.findByEndpointIdAndTargetRoleId(API, STAFF)).thenReturn(List.of(saved));
	}

	private Call only() {
		return service.get(API, STAFF, ME).exchanges().get(0);
	}

	@Test
	@DisplayName("화면, 탐침, 다시 부르기 순서이고 같은 종류면 200과 300번대, 먼저 기록한 것이 앞이다. 하나도 빼지 않는다")
	void orders() {
		givenExchanges(exchange(1, ExchangeKind.CROSS_REPLAY, 200, 0).build(), exchange(2, ExchangeKind.PROBE, 200, 0).build(),
				exchange(3, ExchangeKind.CRAWLED, null, 1).blockReason(BlockReason.SAFE_MODE).build(),
				exchange(4, ExchangeKind.CRAWLED, 404, 2).build(), exchange(5, ExchangeKind.CRAWLED, 200, 9).build(),
				exchange(6, ExchangeKind.CRAWLED, 302, 3).build(), exchange(7, ExchangeKind.CRAWLED, 200, 9).build());
		assertThat(service.get(API, STAFF, ME).exchanges()).extracting(Call::exchangeId)
				.containsExactly(6L, 5L, 7L, 3L, 4L, 2L, 1L);
	}

	@Test
	@DisplayName("저장된 요청과 응답을 그대로 준다. 토큰과 쿠키도 가리지 않고 별칭은 실행 당시의 것이다")
	void keepsSavedValues() {
		Map<String, String> headers = Map.of("authorization", "Bearer dummy-token", "cookie", "SESSION=dummy");
		givenExchanges(exchange(9001, ExchangeKind.CRAWLED, 403, 0).pageUrl("/documents/{id}").reqHeadersJson(headers)
				.reqBodyType(BodyType.JSON).reqBodyFileKey("bodies/1-req.txt").resHeadersJson(Map.of("server", "dummy"))
				.resContentType("application/json").resSizeBytes(64).resTruncated(true).resBodyFileKey("bodies/1-res.txt")
				.timeMs(18).build());
		when(bodies.read("/results/run-11", "bodies/1-req.txt", 9001L)).thenReturn("{\"a\":1}");
		when(bodies.read("/results/run-11", "bodies/1-res.txt", 9001L)).thenReturn("{\"message\":\"no\"}");
		assertThat(only()).isEqualTo(new Call(9001L, ExchangeKind.CRAWLED, "사원 A",
				"http://target.test:8080/api/documents/3", "/documents/{id}", headers, BodyType.JSON, "{\"a\":1}", 403, 18,
				Map.of("server", "dummy"), "application/json", 64, "{\"message\":\"no\"}", true, null, NOON));
	}

	@Test
	@DisplayName("막은 요청은 막은 이유가 있고 응답 값은 비어 있다")
	void blocked() {
		givenExchanges(exchange(1, ExchangeKind.CRAWLED, null, 0).blockReason(BlockReason.EXCLUDED).build());
		assertThat(only().blockReason()).isEqualTo(BlockReason.EXCLUDED);
		assertThat(only().statusCode()).isNull();
		assertThat(only().resHeaders()).isNull();
		assertThat(only().resBody()).isNull();
	}

	@Test
	@DisplayName("비로그인으로 보낸 요청의 별칭은 빈 값이다")
	void anonymousAlias() {
		when(exchanges.findByEndpointIdAndTargetRoleId(API, ANONYMOUS)).thenReturn(List.of(
				exchange(1, ExchangeKind.CROSS_REPLAY, 401, 0).targetRoleId(ANONYMOUS).targetAccountId(null).build()));
		assertThat(service.get(API, ANONYMOUS, ME).exchanges()).extracting(Call::accountAlias).containsOnlyNulls();
	}

	@Test
	@DisplayName("파라미터와 고른 역할의 판정은 저장된 그대로다. 필수인지 모르면 빈 값이다")
	void paramsAndAccess() {
		when(params.findByEndpointIdOrderById(API)).thenReturn(List.of(
				EndpointParam.builder().location(ParamLocation.PATH).name("id").valueType("number").required(true)
						.exampleValue("3").build(),
				EndpointParam.builder().location(ParamLocation.QUERY).name("q").build()));
		when(accesses.findById(new EndpointRoleAccess.Key(API, STAFF))).thenReturn(Optional.of(EndpointRoleAccess.builder()
				.endpointId(API).targetRoleId(STAFF).result(AccessResult.ALLOWED).suspicion(Suspicion.SUSPECT).build()));
		EndpointDetailResponse detail = service.get(API, STAFF, ME);
		assertThat(detail.params()).containsExactly(new Param(ParamLocation.PATH, "id", "number", true, "3"),
				new Param(ParamLocation.QUERY, "q", null, null, null));
		assertThat(detail.access()).isEqualTo(new Access(STAFF, AccessResult.ALLOWED, null, Suspicion.SUSPECT));
	}

	@Test
	@DisplayName("그 역할로 보낸 요청이 없으면 빈 배열이고, 판정이 없으면 허용이 아니라 미확인이다")
	void nothingSent() {
		EndpointDetailResponse detail = service.get(API, STAFF, ME);
		assertThat(detail.exchanges()).isEmpty();
		assertThat(detail.access())
				.isEqualTo(new Access(STAFF, AccessResult.UNKNOWN, UnknownReason.NOT_SENT, Suspicion.NONE));
	}

	@Test
	@DisplayName("없는 API와 남의 API는 같은 404이고, 요청과 응답을 조회하지 않는다")
	void rejectsApi() {
		assertCode(() -> service.get(999L, STAFF, ME), ViewErrorCode.ENDPOINT_NOT_FOUND);
		assertCode(() -> service.get(API, STAFF, 2L), ViewErrorCode.ENDPOINT_NOT_FOUND);
		verifyNoInteractions(roles, params, accesses, exchanges, bodies);
	}

	@Test
	@DisplayName("다른 프로젝트의 역할이면 404이고, 요청과 응답을 조회하지 않는다")
	void rejectsRole() {
		assertCode(() -> service.get(API, 99L, ME), ProjectErrorCode.ROLE_NOT_FOUND);
		verifyNoInteractions(params, accesses, exchanges, bodies);
	}

	private static void assertCode(ThrowingCallable call, ErrorCode code) {
		assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
				e -> assertThat(e.getErrorCode()).isEqualTo(code));
	}
}
