package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.crawl.CrawlErrorCode;
import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.service.CrawlRunAccess;
import com.pullkeeper.view.dto.ScreenListResponse.Item;
import com.pullkeeper.view.dto.ScreenListResponse.View;
import com.pullkeeper.view.entity.AccessResult;
import com.pullkeeper.view.entity.BlockReason;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.EndpointRoleAccess;
import com.pullkeeper.view.entity.Exchange;
import com.pullkeeper.view.entity.Screen;
import com.pullkeeper.view.entity.ScreenAccess;
import com.pullkeeper.view.entity.ScreenEndpoint;
import com.pullkeeper.view.entity.ScreenLabel;
import com.pullkeeper.view.entity.ScreenRoleView;
import com.pullkeeper.view.entity.TriggerKind;
import com.pullkeeper.view.entity.UnknownReason;
import com.pullkeeper.view.repository.EndpointRepository;
import com.pullkeeper.view.repository.EndpointRoleAccessRepository;
import com.pullkeeper.view.repository.ExchangeRepository;
import com.pullkeeper.view.repository.ScreenEndpointRepository;
import com.pullkeeper.view.repository.ScreenLabelRepository;
import com.pullkeeper.view.repository.ScreenRepository;
import com.pullkeeper.view.repository.ScreenRoleViewRepository;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 스프링과 DB 없이 화면 목록의 순서와 숫자만 확인 (4.1.1, 4.1.2) */
class ScreenListServiceTest {

	private static final Long RUN = 11L;
	private static final Long ME = 7L;
	private static final Long ADMIN = 5L;
	private static final Long STAFF = 6L;

	private final CrawlRunAccess runAccess = mock(CrawlRunAccess.class);
	private final ScreenRepository screens = mock(ScreenRepository.class);
	private final ScreenLabelRepository labels = mock(ScreenLabelRepository.class);
	private final ScreenRoleViewRepository screenRoleViews = mock(ScreenRoleViewRepository.class);
	private final ScreenEndpointRepository screenEndpoints = mock(ScreenEndpointRepository.class);
	private final EndpointRoleAccessRepository accesses = mock(EndpointRoleAccessRepository.class);
	private final EndpointRepository endpoints = mock(EndpointRepository.class);
	private final ExchangeRepository exchanges = mock(ExchangeRepository.class);
	private final ScreenListService service = new ScreenListService(runAccess, screens, labels,
			new ScreenSummaries(screenRoleViews, screenEndpoints, accesses, endpoints, exchanges));

	@BeforeEach
	void setUp() {
		when(runAccess.requireDone(RUN, ME)).thenReturn(CrawlRun.builder().id(RUN).projectId(3L).build());
	}

	private static Screen screen(Long id, String route, int segments, String sortKey) {
		return Screen.builder().id(id).crawlRunId(RUN).routeTemplate(route).segmentCount(segments).sortKey(sortKey).build();
	}

	private static ScreenRoleView view(Long roleId, String capture) {
		return ScreenRoleView.builder().screenId(1L).targetRoleId(roleId).access(ScreenAccess.UNKNOWN)
				.unknownReason("이 역할로 열지 않음").captureFileKey(capture).build();
	}

	private static ScreenEndpoint link(Long endpointId, Long roleId, TriggerKind trigger) {
		return ScreenEndpoint.builder().screenId(1L).endpointId(endpointId).targetRoleId(roleId).triggerKind(trigger).build();
	}

	private static EndpointRoleAccess access(Long endpointId, Long roleId, AccessResult result, UnknownReason reason) {
		return EndpointRoleAccess.builder().endpointId(endpointId).targetRoleId(roleId).result(result).unknownReason(reason)
				.build();
	}

	private void oneScreen(List<ScreenRoleView> rows, List<ScreenEndpoint> links, List<EndpointRoleAccess> results) {
		when(screens.findByCrawlRunId(RUN)).thenReturn(List.of(screen(1L, "/documents", 1, "documents")));
		when(screenRoleViews.findByScreenIdInOrderByTargetRoleId(any())).thenReturn(rows);
		when(screenEndpoints.findByScreenIdIn(any())).thenReturn(links);
		when(accesses.findByEndpointIdIn(any())).thenReturn(results);
	}

	private Item only() {
		return service.list(RUN, ME).screens().get(0);
	}

	@Test
	@DisplayName("찾은 화면이 빠짐없이 열, 정렬 키 순서로 나오고 고정 조각이 변수보다 먼저다")
	void keepsAllScreensInOrder() {
		when(screens.findByCrawlRunId(RUN)).thenReturn(List.of(screen(1L, "/documents/{id}", 2, "documents/~id"),
				screen(2L, "/documents/new", 2, "documents/new"), screen(3L, "/polls", 1, "polls"), screen(4L, "/", 0, "")));
		assertThat(service.list(RUN, ME).screens()).extracting(Item::routeTemplate)
				.containsExactly("/", "/polls", "/documents/new", "/documents/{id}");
	}

	@Test
	@DisplayName("프로젝트에 저장한 이름을 붙이고, 없으면 null이다")
	void attachesNames() {
		when(screens.findByCrawlRunId(RUN))
				.thenReturn(List.of(screen(1L, "/documents", 1, "documents"), screen(2L, "/polls", 1, "polls")));
		when(labels.findByProjectId(3L))
				.thenReturn(List.of(ScreenLabel.builder().routeTemplate("/documents").name("문서 목록").build()));
		assertThat(service.list(RUN, ME).screens()).extracting(Item::name).containsExactly("문서 목록", null);
	}

	@Test
	@DisplayName("전체 API 수는 역할과 계기가 달라도 한 번만 세고, 호출 가능 수는 역할마다 센다")
	void countsEndpoints() {
		oneScreen(List.of(view(ADMIN, null), view(STAFF, null)),
				List.of(link(501L, ADMIN, TriggerKind.ENTRY), link(501L, STAFF, TriggerKind.ENTRY),
						link(501L, ADMIN, TriggerKind.CLICK), link(502L, ADMIN, TriggerKind.CLICK)),
				List.of(access(501L, ADMIN, AccessResult.ALLOWED, null), access(502L, ADMIN, AccessResult.ALLOWED, null),
						access(501L, STAFF, AccessResult.ALLOWED, null), access(502L, STAFF, AccessResult.FORBIDDEN, null)));
		assertThat(only().endpointTotal()).isEqualTo(2);
		assertThat(only().views()).extracting(View::allowedEndpoints).containsExactly(2, 1);
	}

	@Test
	@DisplayName("고른 역할의 사진만 있다고 알려 주고 다른 역할의 사진으로 대신하지 않는다")
	void capturePerRole() {
		oneScreen(List.of(view(ADMIN, "screens/admin#1/documents.png"), view(STAFF, null)), List.of(), List.of());
		assertThat(only().views()).extracting(View::hasCapture).containsExactly(true, false);
	}

	/** 화면을 열 때 API마다 한 번씩 요청해 받은 상태 코드. null은 응답이 없는 요청 */
	private boolean allFailed(Integer... statuses) {
		List<Exchange> sent = new ArrayList<>();
		for (Integer status : statuses) {
			sent.add(Exchange.builder().id(900L + sent.size()).statusCode(status).build());
		}
		return allFailed(sent);
	}

	private boolean allFailed(List<Exchange> sent) {
		oneScreen(List.of(view(ADMIN, null)), sent.stream().map(exchange -> ScreenEndpoint.builder().screenId(1L)
				.endpointId(exchange.getId() - 400).targetRoleId(ADMIN).triggerKind(TriggerKind.ENTRY)
				.exchangeId(exchange.getId()).build()).toList(), List.of());
		when(exchanges.findAllById(any())).thenReturn(sent);
		return only().views().get(0).allRequestsFailed();
	}

	@Test
	@DisplayName("401, 403이 아닌 400번대, 500번대, 응답 없음만 있으면 모두 실패다")
	void marksAllFailed() {
		assertThat(allFailed(400, 404, 500, null)).isTrue();
		assertThat(allFailed(404, 200)).isFalse();
		assertThat(allFailed(404, 302)).isFalse();
	}

	@Test
	@DisplayName("401이나 403이 하나라도 있으면 모두 실패가 아니다")
	void deniedIsNotFailed() {
		assertThat(allFailed(500, 401)).isFalse();
		assertThat(allFailed(500, 403)).isFalse();
	}

	@Test
	@DisplayName("보내지 않은 요청은 빼고 판단하고, 남는 요청이 없으면 모두 실패가 아니다")
	void ignoresNotSent() {
		Exchange blocked = Exchange.builder().id(910L).blockReason(BlockReason.SAFE_MODE).build();
		assertThat(allFailed(List.of(blocked, Exchange.builder().id(911L).statusCode(500).build()))).isTrue();
		assertThat(allFailed(List.of(blocked))).isFalse();
		assertThat(allFailed()).isFalse();
	}

	@Test
	@DisplayName("공통 요청은 빼고 판단한다")
	void ignoresCommon() {
		when(endpoints.findAllById(any())).thenReturn(List.of(Endpoint.builder().id(500L).common(true).build(),
				Endpoint.builder().id(501L).build()));
		assertThat(allFailed(200, 500)).isTrue();
		assertThat(allFailed(500, 200)).isFalse();
		assertThat(allFailed(500)).isFalse();
	}

	@Test
	@DisplayName("다른 역할의 요청과 클릭해서 나간 요청은 보지 않는다")
	void usesOnlyEntryOfRole() {
		oneScreen(List.of(view(ADMIN, null), view(STAFF, null)),
				List.of(link(501L, ADMIN, TriggerKind.ENTRY), link(502L, ADMIN, TriggerKind.CLICK),
						link(501L, STAFF, TriggerKind.ENTRY)),
				List.of(access(501L, ADMIN, AccessResult.UNKNOWN, UnknownReason.SERVER_ERROR),
						access(502L, ADMIN, AccessResult.ALLOWED, null), access(501L, STAFF, AccessResult.ALLOWED, null)));
		assertThat(only().views()).extracting(View::allRequestsFailed).containsExactly(true, false);
	}

	@Test
	@DisplayName("저장한 요청이 없으면 그 역할의 권한 판정으로 대신한다")
	void fallsBackToAccess() {
		oneScreen(List.of(view(ADMIN, null), view(STAFF, null), view(8L, null)),
				List.of(link(501L, ADMIN, TriggerKind.ENTRY), link(502L, ADMIN, TriggerKind.ENTRY),
						link(501L, STAFF, TriggerKind.ENTRY), link(502L, STAFF, TriggerKind.ENTRY),
						link(502L, 8L, TriggerKind.ENTRY)),
				List.of(access(501L, ADMIN, AccessResult.UNKNOWN, UnknownReason.NOT_FOUND),
						access(502L, ADMIN, AccessResult.UNKNOWN, UnknownReason.NOT_SENT),
						access(501L, STAFF, AccessResult.UNKNOWN, UnknownReason.NOT_FOUND),
						access(502L, STAFF, AccessResult.FORBIDDEN, null),
						access(502L, 8L, AccessResult.UNKNOWN, UnknownReason.NOT_SENT)));
		assertThat(only().views()).extracting(View::allRequestsFailed).containsExactly(true, false, false);
	}

	@Test
	@DisplayName("응답의 칸 이름과 값이 명세(VIEW-002)와 같다")
	void matchesSpec() {
		oneScreen(List.of(view(ADMIN, null)), List.of(), List.of());
		assertThat(JsonMapper.builder().build().valueToTree(service.list(RUN, ME)).toString()).isEqualTo(
				"{\"screens\":[{\"screenId\":1,\"routeTemplate\":\"/documents\",\"name\":null,\"segmentCount\":1,"
						+ "\"sortKey\":\"documents\",\"endpointTotal\":0,\"views\":[{\"roleId\":5,\"access\":\"UNKNOWN\","
						+ "\"isEstimated\":false,\"unknownReason\":\"이 역할로 열지 않음\",\"allowedEndpoints\":0,"
						+ "\"allRequestsFailed\":false,\"hasCapture\":false}]}]}");
	}

	@Test
	@DisplayName("내 실행이 아니면 화면을 조회하지도 않는다")
	void rejectsOthersRun() {
		when(runAccess.requireDone(RUN, ME)).thenThrow(new BusinessException(CrawlErrorCode.RUN_NOT_FOUND));
		assertThatThrownBy(() -> service.list(RUN, ME)).isInstanceOf(BusinessException.class);
		verifyNoInteractions(screens, labels);
	}
}
