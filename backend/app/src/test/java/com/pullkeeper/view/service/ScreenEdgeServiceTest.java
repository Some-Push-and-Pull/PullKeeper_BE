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
import com.pullkeeper.view.dto.ScreenEdgeListResponse.Edge;
import com.pullkeeper.view.entity.Screen;
import com.pullkeeper.view.entity.ScreenEdge;
import com.pullkeeper.view.repository.ScreenEdgeRepository;
import com.pullkeeper.view.repository.ScreenRepository;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 스프링과 DB 없이 화면 이동 선을 합치는 규칙만 확인 (4.1.3) */
class ScreenEdgeServiceTest {

	private static final Long RUN = 11L;
	private static final Long ME = 7L;

	private final CrawlRunAccess runAccess = mock(CrawlRunAccess.class);
	private final ScreenRepository screens = mock(ScreenRepository.class);
	private final ScreenEdgeRepository edges = mock(ScreenEdgeRepository.class);
	private final ScreenEdgeService service = new ScreenEdgeService(runAccess, screens, edges);

	@BeforeEach
	void setUp() {
		when(runAccess.requireDone(RUN, ME)).thenReturn(CrawlRun.builder().id(RUN).projectId(3L).build());
		when(screens.findByCrawlRunId(RUN))
				.thenReturn(List.of(Screen.builder().id(100L).build(), Screen.builder().id(101L).build()));
	}

	private static ScreenEdge edge(Long from, Long to, Long roleId, boolean menu, boolean redirect) {
		return ScreenEdge.builder().fromScreenId(from).toScreenId(to).targetRoleId(roleId).viaGlobalMenu(menu)
				.redirect(redirect).build();
	}

	private void given(ScreenEdge... saved) {
		when(edges.findByFromScreenIdInOrderById(List.of(100L, 101L))).thenReturn(List.of(saved));
	}

	@Test
	@DisplayName("역할만 다른 이동은 하나로 합치고 역할 번호를 겹치지 않게 모은다")
	void mergesRoles() {
		given(edge(100L, 101L, 7L, false, false), edge(100L, 101L, 5L, false, false), edge(100L, 101L, 7L, false, false));
		assertThat(service.list(RUN, ME).edges()).containsExactly(new Edge(100L, 101L, List.of(5L, 7L), false, false));
	}

	@Test
	@DisplayName("방향, 메뉴 여부, 리다이렉트 여부가 다르면 합치지 않고 모두 내려준다")
	void keepsDifferentKinds() {
		given(edge(100L, 101L, 5L, false, false), edge(101L, 100L, 5L, false, false), edge(100L, 101L, 5L, true, false),
				edge(100L, 101L, 7L, false, true));
		assertThat(service.list(RUN, ME).edges()).containsExactly(new Edge(100L, 101L, List.of(5L), false, false),
				new Edge(101L, 100L, List.of(5L), false, false), new Edge(100L, 101L, List.of(5L), true, false),
				new Edge(100L, 101L, List.of(7L), false, true));
	}

	@Test
	@DisplayName("이동 기록이 없는 실행이면 빈 배열이다")
	void emptyWhenNoEdges() {
		given();
		assertThat(service.list(RUN, ME).edges()).isEmpty();
	}

	@Test
	@DisplayName("응답의 칸 이름과 값이 명세(VIEW-003)와 같다")
	void matchesSpec() {
		given(edge(100L, 101L, 5L, false, false), edge(100L, 101L, 7L, false, false));
		assertThat(JsonMapper.builder().build().valueToTree(service.list(RUN, ME)).toString()).isEqualTo(
				"{\"edges\":[{\"fromScreenId\":100,\"toScreenId\":101,\"roleIds\":[5,7],\"viaGlobalMenu\":false,"
						+ "\"isRedirect\":false}]}");
	}

	@Test
	@DisplayName("내 실행이 아니거나 아직 저장 전인 실행이면 이동을 조회하지 않는다")
	void rejectsRun() {
		when(runAccess.requireDone(RUN, ME)).thenThrow(new BusinessException(CrawlErrorCode.RUN_NOT_FOUND));
		assertThatThrownBy(() -> service.list(RUN, ME)).isInstanceOf(BusinessException.class);
		verifyNoInteractions(screens, edges);
	}
}
