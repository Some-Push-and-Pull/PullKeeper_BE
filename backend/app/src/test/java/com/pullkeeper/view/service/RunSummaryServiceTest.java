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
import com.pullkeeper.view.dto.RunSummaryResponse;
import com.pullkeeper.view.dto.RunSummaryResponse.Role;
import com.pullkeeper.view.entity.AccessResult;
import com.pullkeeper.view.entity.CollectSource;
import com.pullkeeper.view.entity.ScreenAccess;
import com.pullkeeper.view.entity.UnknownReason;
import com.pullkeeper.view.repository.RunSummaryRepository;
import com.pullkeeper.view.repository.RunSummaryRepository.EndpointCount;
import com.pullkeeper.view.repository.RunSummaryRepository.ScreenCount;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 스프링과 DB 없이 상단 요약의 역할 순서와 숫자만 확인 (4.2.1) */
class RunSummaryServiceTest {

	private static final Long RUN = 11L;
	private static final Long ME = 1L;
	/** 역할 번호가 128을 넘어도 같은 역할로 비교하는지 함께 확인 */
	private static final Long ADMIN = 1005L;
	private static final Long STAFF = 1007L;
	private static final Long ANONYMOUS = 1008L;

	private final CrawlRunAccess runAccess = mock(CrawlRunAccess.class);
	private final RunSummaryRepository summaries = mock(RunSummaryRepository.class);
	private final RunSummaryService service = new RunSummaryService(runAccess, summaries);

	@BeforeEach
	void setUp() {
		when(runAccess.requireDone(RUN, ME)).thenReturn(CrawlRun.builder().id(RUN).projectId(3L)
				.configSnapshotJson(Map.of("roles", List.of(role(ANONYMOUS, "비로그인", null), role(STAFF, "사원", 2),
						role(ADMIN, "관리자", 1)))).build());
	}

	private static Map<String, Object> role(Long id, String name, Integer rankLevel) {
		Map<String, Object> role = new LinkedHashMap<>();
		role.put("roleId", id);
		role.put("displayName", name);
		role.put("rankLevel", rankLevel);
		role.put("isAnonymous", rankLevel == null);
		role.put("accounts", List.of());
		return role;
	}

	private static EndpointCount count(Long roleId, AccessResult result, UnknownReason reason, long total) {
		return new EndpointCount(roleId, result, reason, total);
	}

	private Role find(Long roleId) {
		return service.get(RUN, ME).roles().stream().filter(role -> role.roleId().equals(roleId)).findFirst().orElseThrow();
	}

	@Test
	@DisplayName("역할은 실행 당시의 이름으로 직급이 높은 순서로 나오고, 처음 고를 역할은 직급 1이다")
	void ordersRoles() {
		RunSummaryResponse summary = service.get(RUN, ME);
		assertThat(summary.defaultRoleId()).isEqualTo(ADMIN);
		assertThat(summary.roles()).extracting(Role::displayName).containsExactly("관리자", "사원", "비로그인");
	}

	@Test
	@DisplayName("전체 화면 수와 API 수를 주고, 출처는 화면, 탐침, 공개 문서 순서다")
	void totalsAndSources() {
		when(summaries.countScreens(RUN)).thenReturn(17L);
		when(summaries.countEndpoints(RUN)).thenReturn(39L);
		when(summaries.findSources(RUN))
				.thenReturn(List.of(CollectSource.API_DOC, CollectSource.PROBE, CollectSource.BROWSER));
		RunSummaryResponse summary = service.get(RUN, ME);
		assertThat(summary.screenTotal()).isEqualTo(17);
		assertThat(summary.endpointTotal()).isEqualTo(39);
		assertThat(summary.sources())
				.containsExactly(CollectSource.BROWSER, CollectSource.PROBE, CollectSource.API_DOC);
	}

	@Test
	@DisplayName("역할마다 ALLOWED인 API와 ENTERED인 화면만 센다")
	void countsPerRole() {
		when(summaries.countEndpointsByResult(RUN)).thenReturn(List.of(count(ADMIN, AccessResult.ALLOWED, null, 39),
				count(STAFF, AccessResult.ALLOWED, null, 34), count(STAFF, AccessResult.FORBIDDEN, null, 3),
				count(STAFF, AccessResult.UNKNOWN, UnknownReason.NOT_SENT, 2)));
		when(summaries.countScreensByAccess(RUN)).thenReturn(List.of(new ScreenCount(STAFF, ScreenAccess.ENTERED, 14),
				new ScreenCount(STAFF, ScreenAccess.DENIED, 2), new ScreenCount(STAFF, ScreenAccess.UNKNOWN, 1)));
		assertThat(find(ADMIN).allowedEndpoints()).isEqualTo(39);
		assertThat(find(STAFF)).isEqualTo(new Role(STAFF, "사원", 14, 34, false));
	}

	@Test
	@DisplayName("판정이 모두 LOGIN_FAILED인 역할만 로그인 실패이고 API 수가 null이다")
	void marksLoginFailed() {
		when(summaries.countEndpointsByResult(RUN))
				.thenReturn(List.of(count(ADMIN, AccessResult.UNKNOWN, UnknownReason.LOGIN_FAILED, 39),
						count(STAFF, AccessResult.UNKNOWN, UnknownReason.NOT_SENT, 39)));
		assertThat(find(ADMIN).loginFailed()).isTrue();
		assertThat(find(ADMIN).allowedEndpoints()).isNull();
		assertThat(find(STAFF).loginFailed()).isFalse();
		assertThat(find(STAFF).allowedEndpoints()).isZero();
	}

	@Test
	@DisplayName("찾은 API가 없으면 로그인 실패가 아니라 0개다")
	void noEndpoints() {
		assertThat(find(ADMIN)).isEqualTo(new Role(ADMIN, "관리자", 0, 0, false));
	}

	@Test
	@DisplayName("남의 실행이나 끝나지 않은 실행이면 아무것도 세지 않는다")
	void rejectsRun() {
		when(runAccess.requireDone(RUN, ME)).thenThrow(new BusinessException(CrawlErrorCode.RUN_NOT_DONE));
		assertThatThrownBy(() -> service.get(RUN, ME)).isInstanceOf(BusinessException.class);
		verifyNoInteractions(summaries);
	}
}
