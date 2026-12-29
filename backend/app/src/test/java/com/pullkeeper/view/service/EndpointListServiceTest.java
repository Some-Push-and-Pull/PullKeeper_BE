package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.crawl.CrawlErrorCode;
import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.service.CrawlRunAccess;
import com.pullkeeper.view.dto.EndpointListResponse.Access;
import com.pullkeeper.view.dto.EndpointListResponse.Item;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 스프링과 DB 없이 API 목록의 순서, 판정, 보내는 값만 확인 (4.2.3, 4.4.1) */
class EndpointListServiceTest {

	private static final Long RUN = 11L;
	private static final Long ME = 1L;
	private static final Long ADMIN = 1005L;
	private static final Long STAFF = 1007L;
	private static final Long ANONYMOUS = 1008L;

	private final CrawlRunAccess runAccess = mock(CrawlRunAccess.class);
	private final EndpointListRepository repository = mock(EndpointListRepository.class);
	private final EndpointListService service = new EndpointListService(runAccess, repository);

	@BeforeEach
	void setUp() {
		when(runAccess.requireDone(RUN, ME)).thenReturn(CrawlRun.builder().id(RUN)
				.configSnapshotJson(Map.of("roles", List.of(role(ANONYMOUS, null), role(STAFF, 2), role(ADMIN, 1)))).build());
	}

	private static Map<String, Object> role(Long id, Integer rankLevel) {
		Map<String, Object> role = new LinkedHashMap<>();
		role.put("roleId", id);
		role.put("rankLevel", rankLevel);
		role.put("isAnonymous", rankLevel == null);
		role.put("accounts", List.of());
		return role;
	}

	private static Endpoint endpoint(Long id, String sortKey) {
		return Endpoint.builder().id(id).crawlRunId(RUN).method("GET").host("target.test:8080").pathTemplate("/api/" + sortKey)
				.folderPath("/documents").sortKey(sortKey).build();
	}

	private void givenEndpoints(Endpoint... endpoints) {
		when(repository.findEndpoints(RUN)).thenReturn(List.of(endpoints));
	}

	private Item only() {
		return service.list(RUN, ME).endpoints().get(0);
	}

	@Test
	@DisplayName("고정 경로가 변수보다, 상위 경로가 하위 경로보다 먼저이고 메서드 순서를 지키며 하나도 빠지지 않는다")
	void ordersAll() {
		givenEndpoints(endpoint(1L, "documents/~id/comments#1"), endpoint(2L, "documents/~id#5"),
				endpoint(3L, "documents/~id#1"), endpoint(4L, "documents/search#1"), endpoint(5L, "documents#1"),
				endpoint(6L, "board#1"));
		assertThat(service.list(RUN, ME).endpoints()).extracting(Item::endpointId).containsExactly(6L, 5L, 4L, 3L, 2L, 1L);
	}

	@Test
	@DisplayName("판정, 미확인 이유, 의심 정도를 저장된 그대로 주고 역할은 직급이 높은 순서다")
	void keepsStoredAccess() {
		givenEndpoints(endpoint(1L, "documents#1"));
		when(repository.findAccesses(RUN)).thenReturn(List.of(
				access(1L, ANONYMOUS, AccessResult.UNAUTHORIZED, null, Suspicion.NONE),
				access(1L, ADMIN, AccessResult.UNKNOWN, UnknownReason.LOGIN_FAILED, Suspicion.NONE),
				access(1L, STAFF, AccessResult.ALLOWED, null, Suspicion.SUSPECT)));
		assertThat(only().access()).containsExactly(
				new Access(ADMIN, AccessResult.UNKNOWN, UnknownReason.LOGIN_FAILED, Suspicion.NONE),
				new Access(STAFF, AccessResult.ALLOWED, null, Suspicion.SUSPECT),
				new Access(ANONYMOUS, AccessResult.UNAUTHORIZED, null, Suspicion.NONE));
	}

	private static EndpointRoleAccess access(Long endpointId, Long roleId, AccessResult result, UnknownReason reason,
			Suspicion suspicion) {
		return EndpointRoleAccess.builder().endpointId(endpointId).targetRoleId(roleId).result(result).unknownReason(reason)
				.suspicion(suspicion).build();
	}

	@Test
	@DisplayName("판정이 저장되지 않은 칸은 빠지거나 허용이 되지 않고 미확인으로 나온다")
	void fillsMissingAccess() {
		givenEndpoints(endpoint(1L, "documents#1"));
		assertThat(only().access()).hasSize(3).allSatisfy(access -> {
			assertThat(access.result()).isEqualTo(AccessResult.UNKNOWN);
			assertThat(access.unknownReason()).isEqualTo(UnknownReason.NOT_SENT);
		});
	}

	@Test
	@DisplayName("응답이 하나라도 있으면 FULL, 요청만 있으면 REQUEST_ONLY, 기록이 없으면 ADDRESS_ONLY다")
	void recordStates() {
		givenEndpoints(endpoint(1L, "a#1"), endpoint(2L, "b#1"), endpoint(3L, "c#1"));
		when(repository.countExchanges(RUN)).thenReturn(List.of(new ExchangeCount(1L, 1), new ExchangeCount(2L, 0)));
		assertThat(service.list(RUN, ME).endpoints()).extracting(Item::recordState)
				.containsExactly(RecordState.FULL, RecordState.REQUEST_ONLY, RecordState.ADDRESS_ONLY);
	}

	@Test
	@DisplayName("보내는 값에서 로그인용 헤더는 대소문자와 상관없이 빼고 쿠키도 뺀다. 다른 헤더는 남고 같은 이름은 한 번만 나온다")
	void paramNames() {
		givenEndpoints(endpoint(1L, "documents#1"));
		when(repository.findParams(RUN)).thenReturn(List.of(param(ParamLocation.QUERY, "keyword"),
				param(ParamLocation.BODY, "keyword"), param(ParamLocation.HEADER, "X-CSRF-Token"),
				param(ParamLocation.HEADER, "authorization"), param(ParamLocation.COOKIE, "SESSION"),
				param(ParamLocation.HEADER, "x-user-role"), param(ParamLocation.PATH, "id")));
		assertThat(only().paramNames()).containsExactly("keyword", "x-user-role", "id");
	}

	@Test
	@DisplayName("이름이 cookie여도 헤더가 아닌 본문 값이면 빼지 않는다")
	void keepsBodyWithSameName() {
		givenEndpoints(endpoint(1L, "documents#1"));
		when(repository.findParams(RUN)).thenReturn(List.of(param(ParamLocation.BODY, "cookie")));
		assertThat(only().paramNames()).containsExactly("cookie");
	}

	private static ParamRow param(ParamLocation location, String name) {
		return new ParamRow(1L, location, name);
	}

	@Test
	@DisplayName("출처와 화면은 그 API의 것만 주고, 출처는 화면, 탐침, 공개 문서 순서다")
	void sourcesAndScreens() {
		givenEndpoints(endpoint(1L, "a#1"), endpoint(2L, "b#1"));
		when(repository.findSources(RUN)).thenReturn(List.of(new SourceRow(1L, CollectSource.API_DOC),
				new SourceRow(1L, CollectSource.PROBE), new SourceRow(1L, CollectSource.BROWSER)));
		when(repository.findScreens(RUN)).thenReturn(List.of(new ScreenRow(1L, 101L), new ScreenRow(2L, 101L),
				new ScreenRow(1L, 102L)));
		List<Item> items = service.list(RUN, ME).endpoints();
		assertThat(items.get(0).sources())
				.containsExactly(CollectSource.BROWSER, CollectSource.PROBE, CollectSource.API_DOC);
		assertThat(items.get(0).screenIds()).containsExactly(101L, 102L);
		assertThat(items.get(1).sources()).isEmpty();
		assertThat(items.get(1).screenIds()).containsExactly(101L);
	}

	@Test
	@DisplayName("남의 실행이나 끝나지 않은 실행이면 아무것도 조회하지 않는다")
	void rejectsRun() {
		when(runAccess.requireDone(RUN, ME)).thenThrow(new BusinessException(CrawlErrorCode.RUN_NOT_DONE));
		assertThatThrownBy(() -> service.list(RUN, ME)).isInstanceOf(BusinessException.class);
		verifyNoInteractions(repository);
	}
}
