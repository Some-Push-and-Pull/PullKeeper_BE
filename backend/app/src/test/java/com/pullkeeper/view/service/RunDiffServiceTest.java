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
import com.pullkeeper.project.entity.RunMode;
import com.pullkeeper.view.dto.RunDiffResponse;
import com.pullkeeper.view.dto.RunDiffResponse.ChangedEndpoint;
import com.pullkeeper.view.entity.CollectSource;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.Screen;
import com.pullkeeper.view.repository.EndpointListRepository;
import com.pullkeeper.view.repository.EndpointListRepository.SourceRow;
import com.pullkeeper.view.repository.ScreenRepository;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 스프링과 DB 없이 실행 번호만 다른 두 벌의 화면과 API를 비교 (4.5.2) */
class RunDiffServiceTest {

	private static final Long OLD = 11L;
	private static final Long NEW = 12L;
	private static final Long ME = 1L;
	private static final String URL = "http://pushme.test:8080";
	private static final String HOST = "pushme.test:8080";

	private final CrawlRunAccess runAccess = mock(CrawlRunAccess.class);
	private final ScreenRepository screens = mock(ScreenRepository.class);
	private final EndpointListRepository endpoints = mock(EndpointListRepository.class);
	private final RunDiffService service = new RunDiffService(runAccess, screens, endpoints);

	private final CrawlRun run = run(NEW, URL, RunMode.SAFE);
	private long nextId = 1000;

	@BeforeEach
	void setUp() {
		when(runAccess.requireDone(NEW, ME)).thenReturn(run);
		previous(URL, RunMode.SAFE);
	}

	private static CrawlRun run(Long id, String url, RunMode mode) {
		return CrawlRun.builder().id(id).projectId(3L).runMode(mode).configSnapshotJson(Map.of("targetBaseUrl", url)).build();
	}

	private void previous(String url, RunMode mode) {
		when(runAccess.findPreviousDone(run)).thenReturn(Optional.of(run(OLD, url, mode)));
	}

	private void saveScreens(Long runId, String... templates) {
		when(screens.findByCrawlRunId(runId)).thenReturn(Arrays.stream(templates).map(template -> Screen.builder()
				.id(nextId++).crawlRunId(runId).routeTemplate(template).segmentCount(PathTemplates.segments(template).size())
				.sortKey(PathTemplates.sortKey(PathTemplates.segments(template))).build()).toList());
	}

	private record Api(String method, String host, String template, CollectSource... sources) {
	}

	private static Api get(String template, CollectSource... sources) {
		return new Api("GET", HOST, template, sources.length == 0 ? new CollectSource[] {CollectSource.BROWSER} : sources);
	}

	/** 같은 API도 실행마다 번호가 다름 */
	private void saveEndpoints(Long runId, Api... apis) {
		List<Endpoint> saved = new ArrayList<>();
		List<SourceRow> sources = new ArrayList<>();
		for (Api api : apis) {
			Long id = nextId++;
			saved.add(Endpoint.builder().id(id).crawlRunId(runId).method(api.method()).host(api.host())
					.pathTemplate(api.template()).sortKey(api.template() + " " + api.method()).build());
			Arrays.stream(api.sources()).forEach(source -> sources.add(new SourceRow(id, source)));
		}
		when(endpoints.findEndpoints(runId)).thenReturn(saved);
		when(endpoints.findSources(runId)).thenReturn(sources);
	}

	private static ChangedEndpoint changed(String template) {
		return new ChangedEndpoint("GET", HOST, template);
	}

	@Test
	@DisplayName("앞 실행에 없던 것은 새로 찾은 것, 새 실행에 없는 것은 없어진 것이고 목록 순서대로 준다")
	void findsChanges() {
		saveScreens(OLD, "/", "/login", "/old");
		saveScreens(NEW, "/docs/{id}", "/", "/login", "/board");
		saveEndpoints(OLD, get("/api/users"), get("/api/documents/export"));
		saveEndpoints(NEW, get("/api/users"), get("/api/zip"), get("/api/documents"));
		assertThat(service.get(NEW, ME)).isEqualTo(new RunDiffResponse(OLD, false, false,
				List.of("/board", "/docs/{id}"), List.of("/old"),
				List.of(changed("/api/documents"), changed("/api/zip")), List.of(changed("/api/documents/export"))));
	}

	@Test
	@DisplayName("번호만 다르고 내용이 같은 두 실행이면 목록이 모두 비어 있다")
	void sameRuns() {
		for (Long id : List.of(OLD, NEW)) {
			saveScreens(id, "/", "/docs/{id}");
			saveEndpoints(id, get("/api/users"), get("/api/docs/{id}", CollectSource.PROBE));
		}
		assertThat(service.get(NEW, ME)).isEqualTo(RunDiffResponse.notCompared(OLD, false, false));
	}

	@Test
	@DisplayName("메서드, 호스트, 경로 틀 중 하나라도 다르거나 대소문자가 다르면 다른 API다")
	void comparesAllKeys() {
		saveEndpoints(OLD, get("/api/users"));
		saveEndpoints(NEW, new Api("POST", HOST, "/api/users", CollectSource.BROWSER),
				new Api("GET", "api.pushme.test", "/api/users", CollectSource.BROWSER), get("/api/Users"));
		RunDiffResponse diff = service.get(NEW, ME);
		assertThat(diff.addedEndpoints()).hasSize(3);
		assertThat(diff.removedEndpoints()).containsExactly(changed("/api/users"));
	}

	@Test
	@DisplayName("출처가 MANUAL뿐인 API는 어느 쪽에 있어도 세지 않고, 다른 출처도 있으면 센다")
	void skipsManualOnly() {
		saveEndpoints(OLD, get("/api/manual-old", CollectSource.MANUAL),
				get("/api/both", CollectSource.MANUAL, CollectSource.BROWSER));
		saveEndpoints(NEW, get("/api/manual-new", CollectSource.MANUAL));
		RunDiffResponse diff = service.get(NEW, ME);
		assertThat(diff.addedEndpoints()).isEmpty();
		assertThat(diff.removedEndpoints()).containsExactly(changed("/api/both"));
	}

	@Test
	@DisplayName("사람이 넣은 API를 이번에는 엔진도 찾았으면 두 목록에 다 있으므로 새로 찾은 것이 아니다")
	void manualFoundByEngine() {
		saveEndpoints(OLD, get("/api/hidden", CollectSource.MANUAL));
		saveEndpoints(NEW, get("/api/hidden", CollectSource.MANUAL, CollectSource.BROWSER));
		assertThat(service.get(NEW, ME)).isEqualTo(RunDiffResponse.notCompared(OLD, false, false));
	}

	@Test
	@DisplayName("앞에 성공한 실행이 없으면 baseRunId가 null이고 조회하지 않는다")
	void noPreviousRun() {
		when(runAccess.findPreviousDone(run)).thenReturn(Optional.empty());
		assertThat(service.get(NEW, ME)).isEqualTo(RunDiffResponse.notCompared(null, false, false));
		verifyNoInteractions(screens, endpoints);
	}

	@Test
	@DisplayName("대상 URL이 바뀌었으면 표시만 하고 비교하지 않는다")
	void targetChanged() {
		previous("http://other.test", RunMode.FULL);
		assertThat(service.get(NEW, ME)).isEqualTo(RunDiffResponse.notCompared(OLD, true, true));
		verifyNoInteractions(screens, endpoints);
	}

	@Test
	@DisplayName("실행 모드가 달라도 비교하고 모드가 다르다고 표시한다")
	void modeChanged() {
		previous(URL, RunMode.FULL);
		saveEndpoints(NEW, get("/api/users"));
		RunDiffResponse diff = service.get(NEW, ME);
		assertThat(diff.isModeChanged()).isTrue();
		assertThat(diff.addedEndpoints()).containsExactly(changed("/api/users"));
	}

	@Test
	@DisplayName("남의 실행이나 끝나지 않은 실행이면 아무것도 조회하지 않는다")
	void rejectsRun() {
		when(runAccess.requireDone(NEW, ME)).thenThrow(new BusinessException(CrawlErrorCode.RUN_NOT_DONE));
		assertThatThrownBy(() -> service.get(NEW, ME)).isInstanceOf(BusinessException.class);
		verifyNoInteractions(screens, endpoints);
	}
}
