package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.service.CrawlRunAccess;
import com.pullkeeper.view.ViewErrorCode;
import com.pullkeeper.view.dto.ScreenDetailResponse;
import com.pullkeeper.view.dto.ScreenDetailResponse.Call;
import com.pullkeeper.view.entity.AccessResult;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.EndpointRoleAccess;
import com.pullkeeper.view.entity.Screen;
import com.pullkeeper.view.entity.ScreenAccess;
import com.pullkeeper.view.entity.ScreenEndpoint;
import com.pullkeeper.view.entity.ScreenLabel;
import com.pullkeeper.view.entity.ScreenRoleView;
import com.pullkeeper.view.entity.TriggerKind;
import com.pullkeeper.view.entity.UiElement;
import com.pullkeeper.view.entity.UnknownReason;
import com.pullkeeper.view.repository.EndpointRepository;
import com.pullkeeper.view.repository.EndpointRoleAccessRepository;
import com.pullkeeper.view.repository.ExchangeRepository;
import com.pullkeeper.view.repository.ScreenEndpointRepository;
import com.pullkeeper.view.repository.ScreenLabelRepository;
import com.pullkeeper.view.repository.ScreenRepository;
import com.pullkeeper.view.repository.ScreenRoleViewRepository;
import com.pullkeeper.view.repository.UiElementRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 스프링과 DB 없이 화면 상세의 값과 API 목록만 확인 (4.3.1) */
class ScreenDetailServiceTest {

	private static final Long SCREEN = 101L;
	private static final Long ADMIN = 5L;
	private static final Long STAFF = 7L;
	private static final Long ME = 1L;

	private final CrawlRunAccess runAccess = mock(CrawlRunAccess.class);
	private final ScreenRepository screens = mock(ScreenRepository.class);
	private final ScreenLabelRepository labels = mock(ScreenLabelRepository.class);
	private final EndpointRepository endpoints = mock(EndpointRepository.class);
	private final UiElementRepository uiElements = mock(UiElementRepository.class);
	private final ScreenRoleViewRepository screenRoleViews = mock(ScreenRoleViewRepository.class);
	private final ScreenEndpointRepository screenEndpoints = mock(ScreenEndpointRepository.class);
	private final EndpointRoleAccessRepository accesses = mock(EndpointRoleAccessRepository.class);
	private final ScreenDetailService service = new ScreenDetailService(runAccess, screens, labels, endpoints, uiElements,
			new ScreenSummaries(screenRoleViews, screenEndpoints, accesses, endpoints, mock(ExchangeRepository.class)));

	@BeforeEach
	void setUp() {
		when(screens.findById(SCREEN)).thenReturn(Optional.of(
				Screen.builder().id(SCREEN).crawlRunId(11L).routeTemplate("/documents/{id}").build()));
		when(runAccess.findOwned(11L, ME)).thenReturn(Optional.of(CrawlRun.builder().id(11L).projectId(3L).build()));
	}

	private static ScreenEndpoint link(Long endpointId, Long roleId, TriggerKind trigger, Long elementId) {
		return ScreenEndpoint.builder().screenId(SCREEN).endpointId(endpointId).targetRoleId(roleId).triggerKind(trigger)
				.uiElementId(elementId).build();
	}

	private static Endpoint endpoint(Long id, String sortKey, boolean common) {
		return Endpoint.builder().id(id).sortKey(sortKey).common(common).build();
	}

	private static UiElement element(Long id, String text, String kind) {
		return UiElement.builder().id(id).text(text).kind(kind).build();
	}

	@Test
	@DisplayName("이 화면이 부른 API가 한 번씩만, 정렬 키 순서로 나오고 계기는 모은다")
	void listsCalledEndpoints() {
		when(screenEndpoints.findByScreenIdIn(List.of(SCREEN))).thenReturn(List.of(
				link(501L, ADMIN, TriggerKind.CLICK, null), link(501L, STAFF, TriggerKind.ENTRY, null),
				link(501L, STAFF, TriggerKind.CLICK, null), link(502L, ADMIN, TriggerKind.ENTRY, null)));
		when(endpoints.findAllById(Set.of(501L, 502L)))
				.thenReturn(List.of(endpoint(501L, "documents/~id#1", false), endpoint(502L, "alarms#1", true)));
		assertThat(service.get(SCREEN, ME).endpoints()).containsExactly(
				new Call(502L, true, List.of(TriggerKind.ENTRY), List.of(), List.of()),
				new Call(501L, false, List.of(TriggerKind.ENTRY, TriggerKind.CLICK), List.of(), List.of()));
	}

	@Test
	@DisplayName("버튼 글자와 종류는 같은 순서로 나오고, 글자를 모르는 요소와 겹치는 요소는 뺀다")
	void pairsElements() {
		when(screenEndpoints.findByScreenIdIn(List.of(SCREEN))).thenReturn(List.of(
				link(501L, ADMIN, TriggerKind.CLICK, 1L), link(501L, STAFF, TriggerKind.CLICK, 2L),
				link(501L, ADMIN, TriggerKind.SUBMIT, 3L), link(501L, STAFF, TriggerKind.SUBMIT, 4L)));
		when(endpoints.findAllById(Set.of(501L))).thenReturn(List.of(endpoint(501L, "documents#1", false)));
		when(uiElements.findAllById(any())).thenReturn(List.of(element(1L, "가져오기", "BUTTON"),
				element(2L, "가져오기", "BUTTON"), element(3L, "검색", null), element(4L, null, "INPUT")));
		Call call = service.get(SCREEN, ME).endpoints().get(0);
		assertThat(call.elementTexts()).containsExactly("가져오기", "검색");
		assertThat(call.elementKinds()).containsExactly("BUTTON", null);
	}

	@Test
	@DisplayName("응답의 칸 이름과 값이 명세(VIEW-004)와 같다")
	void matchesSpec() {
		when(labels.findByProjectIdAndRouteTemplate(3L, "/documents/{id}"))
				.thenReturn(Optional.of(ScreenLabel.builder().name("문서 상세").build()));
		when(screenRoleViews.findByScreenIdInOrderByTargetRoleId(List.of(SCREEN))).thenReturn(List.of(ScreenRoleView.builder()
				.screenId(SCREEN).targetRoleId(STAFF).access(ScreenAccess.DENIED).estimated(true)
				.rawUrl("http://pushme.test:5173/documents/3").blockedUrlsJson(List.of("/documents/3"))
				.captureFileKey("screens/staff#2/documents_{id}.png").capturedAt(LocalDateTime.of(2026, 12, 28, 10, 7, 11))
				.build()));
		when(screenEndpoints.findByScreenIdIn(List.of(SCREEN))).thenReturn(List.of(link(501L, STAFF, TriggerKind.CLICK, 1L)));
		when(accesses.findByEndpointIdIn(Set.of(501L))).thenReturn(List.of(EndpointRoleAccess.builder().endpointId(501L)
				.targetRoleId(STAFF).result(AccessResult.ALLOWED).build()));
		when(endpoints.findAllById(Set.of(501L))).thenReturn(List.of(endpoint(501L, "documents#1", false)));
		when(uiElements.findAllById(any())).thenReturn(List.of(element(1L, "가져오기", "BUTTON")));

		assertThat(JsonMapper.builder().build().valueToTree(service.get(SCREEN, ME)).toString()).isEqualTo(
				"{\"screenId\":101,\"routeTemplate\":\"/documents/{id}\",\"name\":\"문서 상세\",\"views\":[{\"roleId\":7,"
						+ "\"access\":\"DENIED\",\"isEstimated\":true,\"unknownReason\":null,\"allowedEndpoints\":1,"
						+ "\"allRequestsFailed\":false,\"hasCapture\":true,\"rawUrl\":\"http://pushme.test:5173/documents/3\","
						+ "\"redirectTo\":null,\"blockedUrls\":[\"/documents/3\"],\"capturedAt\":\"2026-12-28T10:07:11\"}],"
						+ "\"endpoints\":[{\"endpointId\":501,\"isCommon\":false,\"triggers\":[\"CLICK\"],"
						+ "\"elementTexts\":[\"가져오기\"],\"elementKinds\":[\"BUTTON\"]}]}");
	}

	@Test
	@DisplayName("열 때 보낸 요청이 모두 실패하면 이유를 함께 알리고, 진입 판정의 이유가 있으면 뒤에 붙인다")
	void explainsAllFailed() {
		when(screenRoleViews.findByScreenIdInOrderByTargetRoleId(List.of(SCREEN))).thenReturn(List.of(
				ScreenRoleView.builder().screenId(SCREEN).targetRoleId(ADMIN).access(ScreenAccess.ENTERED).build(),
				ScreenRoleView.builder().screenId(SCREEN).targetRoleId(STAFF).access(ScreenAccess.UNKNOWN)
						.unknownReason("열었지만 도착을 확인하지 못함").build()));
		when(screenEndpoints.findByScreenIdIn(List.of(SCREEN))).thenReturn(List.of(
				link(501L, ADMIN, TriggerKind.ENTRY, null), link(501L, STAFF, TriggerKind.ENTRY, null)));
		when(accesses.findByEndpointIdIn(Set.of(501L))).thenReturn(List.of(failed(ADMIN), failed(STAFF)));
		assertThat(service.get(SCREEN, ME).views()).extracting(ScreenDetailResponse.View::unknownReason).containsExactly(
				"화면을 열 때 보낸 요청이 모두 실패함", "열었지만 도착을 확인하지 못함, 화면을 열 때 보낸 요청이 모두 실패함");
	}

	private static EndpointRoleAccess failed(Long roleId) {
		return EndpointRoleAccess.builder().endpointId(501L).targetRoleId(roleId).result(AccessResult.UNKNOWN)
				.unknownReason(UnknownReason.SERVER_ERROR).build();
	}

	@Test
	@DisplayName("API를 부르지 않는 화면은 빈 목록이고, 막힌 주소를 모르면 빈 배열이다")
	void emptyScreen() {
		when(screenRoleViews.findByScreenIdInOrderByTargetRoleId(List.of(SCREEN))).thenReturn(List.of(
				ScreenRoleView.builder().screenId(SCREEN).targetRoleId(ADMIN).access(ScreenAccess.ENTERED).build()));
		ScreenDetailResponse detail = service.get(SCREEN, ME);
		assertThat(detail.name()).isNull();
		assertThat(detail.endpoints()).isEmpty();
		assertThat(detail.views().get(0).blockedUrls()).isEmpty();
	}

	@Test
	@DisplayName("없는 화면과 남의 화면은 똑같이 SCREEN_NOT_FOUND")
	void rejectsOthersScreen() {
		for (Long[] target : new Long[][] { { SCREEN, 2L }, { 999L, ME } }) {
			assertThatThrownBy(() -> service.get(target[0], target[1])).isInstanceOfSatisfying(BusinessException.class,
					e -> assertThat(e.getErrorCode()).isEqualTo(ViewErrorCode.SCREEN_NOT_FOUND));
		}
		verifyNoInteractions(labels, screenRoleViews, endpoints);
	}
}
