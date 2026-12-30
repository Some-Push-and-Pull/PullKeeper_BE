package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pullkeeper.view.entity.BlockReason;
import com.pullkeeper.view.entity.BodyType;
import com.pullkeeper.view.entity.Exchange;
import com.pullkeeper.view.entity.ExchangeKind;
import com.pullkeeper.view.entity.ScreenEndpoint;
import com.pullkeeper.view.entity.TriggerKind;
import com.pullkeeper.view.repository.EndpointRepository;
import com.pullkeeper.view.repository.ExchangeRepository;
import com.pullkeeper.view.repository.ScreenEndpointRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ExchangeSaverTest {

	private static final String HOST = "http://sample.test:8080";
	private static final Map<String, String> JSON = Map.of("content-type", "application/json");
	private static final RunRoles ROLES = new RunRoles(Map.of("roles", List.of(
			Map.of("roleId", 1, "rankLevel", 1, "isAnonymous", false, "accounts", List.of(Map.of("accountId", 11))),
			Map.of("roleId", 2, "rankLevel", 2, "isAnonymous", false, "accounts", List.of(Map.of("accountId", 21))),
			Map.of("roleId", 3, "isAnonymous", true, "accounts", List.of()))));

	private static final EngineResult.Replay NO_REPLAY = new EngineResult.Replay(List.of(), List.of());

	@TempDir Path dir;
	@Mock ExchangeRepository exchanges;
	@Mock ScreenEndpointRepository screenEndpoints;
	@Mock EndpointRepository endpoints;
	@InjectMocks ExchangeSaver saver;

	private final List<Exchange> saved = new ArrayList<>();
	private final List<ScreenEndpoint> links = new ArrayList<>();

	@BeforeEach
	void collectSaved() {
		when(exchanges.saveAll(anyIterable())).thenAnswer(call -> {
			call.<Iterable<Exchange>>getArgument(0).forEach(exchange -> {
				saved.add(exchange);
				ReflectionTestUtils.setField(exchange, "id", 100L + saved.size());
			});
			return saved;
		});
		when(screenEndpoints.saveAll(anyIterable())).thenAnswer(call -> {
			call.<Iterable<ScreenEndpoint>>getArgument(0).forEach(links::add);
			return links;
		});
	}

	@Test
	@DisplayName("역할별 요청과 응답을 저장하고, 잘리지 않은 토큰과 기록 시각은 전체 기록에서 가져온다")
	void savesExchangeByRole() throws Exception {
		EngineResult.Call admin = get("role1#11", "/documents/{id}", "load", "/api/documents/1", "{\"id\":1}");
		EngineResult.Call guest = get("anonymous", null, "load", "/api/documents/1", "{}");
		save(List.of(admin, guest), admin, guest);

		assertThat(saved).extracting(Exchange::getTargetRoleId).containsExactly(1L, 3L);
		assertThat(saved).extracting(Exchange::getTargetAccountId).containsExactly(11L, null);
		Exchange first = saved.get(0);
		assertThat(first.getEndpointId()).isEqualTo(50L);
		assertThat(first.getPageUrl()).isEqualTo("/documents/{id}");
		assertThat(first.getReqHeadersJson()).containsEntry("authorization", "Bearer full-token");
		assertThat(first.getStatusCode()).isEqualTo(200);
		assertThat(first.getReqBodyType()).isEqualTo(BodyType.NONE);
		assertThat(first.getRecordedAt()).isEqualTo(LocalDateTime.ofInstant(Instant.ofEpochMilli(1_000_000L), ZoneId.systemDefault()));
		assertThat(Files.readString(dir.resolve(first.getResBodyFileKey()))).isEqualTo("{\"id\":1}");
	}

	@Test
	@DisplayName("막은 요청은 상태 코드와 응답 없이 막은 이유와 요청 본문을 저장한다")
	void savesBlockedRequest() throws Exception {
		EngineResult.Call blocked = call("role1#11", "/documents/{id}", "submit:저장", "PUT", "/api/documents/1", JSON,
				"{\"title\":\"a\"}", 0, Map.of(), null, "SAFE_MODE");
		save(List.of(blocked), blocked);

		Exchange exchange = saved.get(0);
		assertThat(exchange.getBlockReason()).isEqualTo(BlockReason.SAFE_MODE);
		assertThat(exchange.getStatusCode()).isNull();
		assertThat(exchange.getResHeadersJson()).isNull();
		assertThat(exchange.getResBodyFileKey()).isNull();
		assertThat(exchange.getReqBodyType()).isEqualTo(BodyType.JSON);
		assertThat(Files.readString(dir.resolve(exchange.getReqBodyFileKey()))).isEqualTo("{\"title\":\"a\"}");
	}

	@Test
	@DisplayName("잘린 본문은 엔진의 표시를 떼고 잘림으로 적고, 바이너리 본문은 저장하지 않는다")
	void marksCutAndSkipsBinary() throws Exception {
		EngineResult.Call cut = get("role1#11", "/documents/{id}", "load", "/api/documents/1", "a".repeat(20_000) + "…(+38228)");
		EngineResult.Call binary = call("role2#21", "/documents/{id}", "load", "GET", "/api/documents/1", Map.of(), null, 200,
				Map.of("Content-Type", "application/octet-stream"), "\uFFFD", null);
		save(List.of(cut, binary), cut, binary);

		assertThat(saved.get(0).isResTruncated()).isTrue();
		assertThat(Files.readString(dir.resolve(saved.get(0).getResBodyFileKey()))).hasSize(20_000);
		assertThat(saved.get(1).getResContentType()).isEqualTo("application/octet-stream");
		assertThat(saved.get(1).getResBodyFileKey()).isNull();
	}

	@Test
	@DisplayName("비밀번호를 가려 20,000자보다 짧아진 본문도 잘림으로 적고 표시를 뗀다")
	void marksCutBodyShortenedByMask() throws Exception {
		String masked = "{\"passwordHash\":\"[가림:비밀번호:60]\"}";
		EngineResult.Call cut = get("role1#11", "/documents/{id}", "load", "/api/documents/1", masked + "…(+13893)");
		save(List.of(cut), cut);

		assertThat(saved.get(0).isResTruncated()).isTrue();
		assertThat(Files.readString(dir.resolve(saved.get(0).getResBodyFileKey()))).isEqualTo(masked);
	}

	@Test
	@DisplayName("잘린 요청 본문은 잘린 것을 알 수 있게 표시를 남긴다")
	void keepsCutMarkInRequestBody() throws Exception {
		EngineResult.Call call = call("role1#11", "/documents/{id}", "submit:저장", "PUT", "/api/documents/1", JSON,
				"{\"title\":\"a…(+500)", 200, JSON, "{}", null);
		save(List.of(call), call);

		assertThat(Files.readString(dir.resolve(saved.get(0).getReqBodyFileKey()))).endsWith("…(+500)");
		assertThat(saved.get(0).isResTruncated()).isFalse();
	}

	@Test
	@DisplayName("화면, API, 역할, 계기가 같은 요청은 한 줄로 저장하고 견본이 있으면 잇는다")
	void linksScreenAndEndpoint() {
		EngineResult.Call other = get("role1#11", "/documents/{id}?tab=info", "load", "/api/documents/2", "{}");
		EngineResult.Call sample = get("role1#11", "/documents/{id}", "load", "/api/documents/1", "{}");
		EngineResult.Call click = get("role1#11", "/documents/{id}", "click:새로고침", "/api/documents/1", "{}");
		EngineResult.Call submit = get("role2#21", "/documents/{id}", "submit:enter", "/api/documents/1", "{}");
		save(List.of(other, sample, click, submit), sample);

		assertThat(links).extracting(ScreenEndpoint::getTriggerKind)
				.containsExactly(TriggerKind.ENTRY, TriggerKind.CLICK, TriggerKind.SUBMIT);
		assertThat(links).extracting(ScreenEndpoint::getTargetRoleId).containsExactly(1L, 1L, 2L);
		assertThat(links).extracting(ScreenEndpoint::getExchangeId).containsExactly(101L, null, null);
		assertThat(links).allMatch(link -> link.getScreenId() == 70L && link.getEndpointId() == 50L);
	}

	@Test
	@DisplayName("화면이나 API를 찾지 못한 요청, 로그인에 실패한 계정과 일회용 계정의 요청은 잇지 않는다")
	void skipsUnknown() {
		EngineResult.Call noPage = get("role1#11", null, "load", "/api/documents/1", "{}");
		EngineResult.Call noApi = get("role1#11", "/documents/{id}", "load", "/api/fake", "{}");
		EngineResult.Call failed = get("role9#99", "/documents/{id}", "load", "/api/documents/1", "{}");
		EngineResult.Call disposable = get("disposable", "/documents/{id}", "load", "/api/documents/1", "{}");
		save(List.of(noPage, noApi, failed, disposable), noPage, failed, disposable);

		assertThat(links).isEmpty();
		assertThat(saved).hasSize(1);
	}

	@Test
	@DisplayName("견본이 요청 기록에 없으면 어떤 API인지 알리고 저장을 멈춘다")
	void rejectsUnknownSample() {
		EngineResult.Call sample = get("role1#11", "/documents/{id}", "load", "/api/documents/1", "{}");
		assertThatThrownBy(() -> save(List.of(), sample)).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("GET /api/documents/{id}");
	}

	@Test
	@DisplayName("같은 API라도 화면마다 그 화면에서 받은 응답 코드를 저장한다")
	void savesStatusByScreen() {
		saveLinks(2, status(1, 1, 500), status(2, 1, 200));
		assertThat(links).extracting(ScreenEndpoint::getScreenId).containsExactly(1L, 2L);
		assertThat(links).extracting(ScreenEndpoint::getStatusCode).containsExactly(500, 200);
	}

	@Test
	@DisplayName("한 줄로 합친 요청은 성공, 401과 403, 나머지 실패, 응답 없음 순서로 하나를 저장한다")
	void picksStatusOfMergedCalls() {
		saveLinks(4, status(1, 1, 500), status(1, 1, 403), status(1, 1, 200), status(1, 1, 404),
				status(2, 1, 404), status(2, 1, 401), status(2, 1, 500),
				status(3, 1, 0), status(3, 1, 500),
				blocked(4), status(4, 1, 0));
		assertThat(links).extracting(ScreenEndpoint::getStatusCode).containsExactly(200, 401, 500, 0);
	}

	@Test
	@DisplayName("같은 역할의 계정 하나가 404여도 다른 계정이 성공했으면 성공한 코드를 저장한다")
	void mergesAccountsOfRole() {
		RunRoles twoAccounts = new RunRoles(Map.of("roles", List.of(Map.of("roleId", 1, "rankLevel", 1, "isAnonymous", false,
				"accounts", List.of(Map.of("accountId", 11), Map.of("accountId", 12))))));
		List<EngineResult.Call> calls = List.of(documentCall("role1#11", 1, 404), documentCall("role1#12", 1, 200));
		saver.save(dir, new EngineResult(List.of(), List.of(), List.of(), NO_REPLAY, calls, List.of()), twoAccounts, Set.of(),
				Map.of("/documents/{id}", 70L), Map.of("GET /api/documents/{id}", 50L));
		assertThat(links).extracting(ScreenEndpoint::getStatusCode).containsExactly(200);
	}

	@Test
	@DisplayName("문서 1번이 404, 2번이 200이면 성공한 코드와 그 요청을 함께 잇는다")
	void linksExchangeOfPickedStatus() {
		EngineResult.Call missing = documentCall("role1#11", 1, 404);
		EngineResult.Call found = documentCall("role1#11", 2, 200);
		save(List.of(missing, found), missing, found);
		assertThat(links).extracting(ScreenEndpoint::getStatusCode).containsExactly(200);
		assertThat(links).extracting(ScreenEndpoint::getExchangeId).containsExactly(102L);
	}

	@Test
	@DisplayName("성공한 요청을 저장하지 않았으면 코드만 적고 실패한 요청을 대신 잇지 않는다")
	void doesNotLinkOtherExchange() {
		EngineResult.Call missing = documentCall("role1#11", 1, 404);
		save(List.of(missing, documentCall("role1#11", 2, 200)), missing);
		assertThat(links).extracting(ScreenEndpoint::getStatusCode).containsExactly(200);
		assertThat(links).extracting(ScreenEndpoint::getExchangeId).containsOnlyNulls();
	}

	private static EngineResult.Call documentCall(String role, int id, int status) {
		return call(role, "/documents/{id}", "load", "GET", "/api/documents/" + id, Map.of(), null, status, JSON, null, null);
	}

	@Test
	@DisplayName("보냈는데 응답이 없으면 0, 막아서 보내지 않았으면 null이다")
	void separatesNoResponseFromBlocked() {
		saveLinks(2, status(1, 1, 0), blocked(2));
		assertThat(links).extracting(ScreenEndpoint::getStatusCode).containsExactly(0, null);
	}

	@Test
	@DisplayName("화면 5개 이상이면서 절반 이상에서 부르는 API만 공통 요청으로 표시한다")
	void marksCommon() {
		// API 1은 10개 중 5개, API 2는 10개 중 4개, API 3은 화면 하나에서 여러 번
		List<EngineResult.Call> calls = new ArrayList<>();
		IntStream.rangeClosed(1, 5).forEach(screen -> calls.add(status(screen, 1, 200)));
		IntStream.rangeClosed(6, 9).forEach(screen -> calls.add(status(screen, 2, 200)));
		IntStream.rangeClosed(1, 6).forEach(i -> calls.add(status(10, 3, 200)));
		saveLinks(10, calls.toArray(EngineResult.Call[]::new));
		verify(endpoints).markCommon(Set.of(1001L));
	}

	@Test
	@DisplayName("5개 화면에서 불러도 절반이 안 되거나, 모든 화면에서 불러도 5개가 안 되면 공통 요청이 아니다")
	void doesNotMarkCommon() {
		List<EngineResult.Call> calls = new ArrayList<>();
		IntStream.rangeClosed(1, 5).forEach(screen -> calls.add(status(screen, 1, 200)));
		IntStream.rangeClosed(6, 11).forEach(screen -> calls.add(status(screen, screen, 200)));
		saveLinks(11, calls.toArray(EngineResult.Call[]::new));
		saveLinks(4, status(1, 1, 200), status(2, 1, 200), status(3, 1, 200), status(4, 1, 200));
		verify(endpoints, never()).markCommon(any());
	}

	@Test
	@DisplayName("탐침의 요청과 응답은 종류를 PROBE로 저장하고 화면과 잇지 않는다")
	void savesProbe() throws Exception {
		saveProbes(probe("role1#11", 200, "{\"ok\":true}"), probe("anonymous", 401, "{}"));

		assertThat(saved).extracting(Exchange::getKind).containsOnly(ExchangeKind.PROBE);
		assertThat(saved).extracting(Exchange::getEndpointId).containsOnly(60L);
		assertThat(saved).extracting(Exchange::getTargetRoleId).containsExactly(1L, 3L);
		assertThat(saved).extracting(Exchange::getTargetAccountId).containsExactly(11L, null);
		assertThat(saved).extracting(Exchange::getStatusCode).containsExactly(200, 401);
		assertThat(saved).extracting(Exchange::getPageUrl).containsOnlyNulls();
		assertThat(saved.get(0).getReqHeadersJson()).containsEntry("authorization", "Bearer full-token");
		assertThat(Files.readString(dir.resolve(saved.get(0).getResBodyFileKey()))).isEqualTo("{\"ok\":true}");
		assertThat(links).isEmpty();
	}

	@Test
	@DisplayName("탐침 요청은 계정마다 2개까지 저장하고, 존재를 확인해 준 응답을 먼저 고른다")
	void limitsProbes() {
		saveProbes(probe("role1#11", 403, "{}"), probe("role1#11", 404, "{}"), probe("role1#11", 200, "{}"),
				probe("role9#99", 200, "{}"), probe("role2#21", 403, "{}"));

		assertThat(saved).extracting(Exchange::getStatusCode).containsExactly(200, 403, 403);
		assertThat(saved).extracting(Exchange::getTargetAccountId).containsExactly(11L, 11L, 21L);
	}

	@Test
	@DisplayName("역할을 바꿔 다시 부른 요청과 응답은 CROSS_REPLAY로 저장하고, 화면과 잇지 않고 저장한 요청을 돌려준다")
	void savesReplay() throws Exception {
		List<Exchange> returned = saveReplay("PUT /api/documents/{id}", Map.of("role2#21",
				cell("DENY_403", 403, "/api/documents/3", "{\"message\":\"no\"}")));

		assertThat(returned).isEqualTo(saved).hasSize(1);
		Exchange exchange = saved.get(0);
		assertThat(exchange.getKind()).isEqualTo(ExchangeKind.CROSS_REPLAY);
		assertThat(exchange.getEndpointId()).isEqualTo(51L);
		assertThat(exchange.getTargetRoleId()).isEqualTo(2L);
		assertThat(exchange.getTargetAccountId()).isEqualTo(21L);
		assertThat(exchange.getUrl()).isEqualTo(HOST + "/api/documents/3");
		assertThat(exchange.getPageUrl()).isNull();
		assertThat(exchange.getStatusCode()).isEqualTo(403);
		assertThat(exchange.getReqHeadersJson()).containsEntry("authorization", "Bearer full-token");
		assertThat(exchange.getTimeMs()).isEqualTo(18);
		assertThat(exchange.getResSizeBytes()).isEqualTo(36);
		assertThat(Files.readString(dir.resolve(exchange.getReqBodyFileKey()))).isEqualTo("{\"title\":\"a\"}");
		assertThat(Files.readString(dir.resolve(exchange.getResBodyFileKey()))).isEqualTo("{\"message\":\"no\"}");
		assertThat(links).isEmpty();
	}

	@Test
	@DisplayName("보내지 않은 칸, 응답이 없는 칸, 로그인에 실패한 계정, 목록에 없는 API의 다시 부른 결과는 저장하지 않는다")
	void skipsReplayWithoutResponse() {
		saveReplay("PUT /api/documents/{id}", Map.of(
				"role1#11", cell("SKIPPED_UNSAFE", null, null, null),
				"role2#21", cell("ERROR", 0, "/api/documents/3", null),
				"role9#99", cell("ALLOW", 200, "/api/documents/3", "{}")));
		saveReplay("GET /api/fake-page", Map.of("role1#11", cell("ALLOW", 200, "/api/fake-page", "{}")));
		assertThat(saved).isEmpty();
	}

	private List<Exchange> saveReplay(String key, Map<String, EngineResult.Cell> cells) {
		EngineResult.Replay replay = new EngineResult.Replay(List.of(new EngineResult.Row(key, null, cells)), List.of());
		return saver.save(dir, new EngineResult(List.of(), List.of(), List.of(), replay, List.of(), List.of()), ROLES,
				Set.of("role9#99"), Map.of(), Map.of("PUT /api/documents/{id}", 51L));
	}

	private static EngineResult.Cell cell(String result, Integer status, String path, String resBody) {
		boolean sent = path != null;
		return new EngineResult.Cell(result, status, sent ? HOST + path : null, true,
				sent ? Map.of("authorization", "Bearer full-token") : null, sent ? "{\"title\":\"a\"}" : null, JSON, resBody,
				sent ? 1_000_000L : null, 18, 36, false);
	}

	private void saveProbes(EngineResult.Call... calls) {
		EngineResult.Probe probe = new EngineResult.Probe("/api/health", HOST + "/api/health", true,
				Map.of("role1#11", cell("ALLOW", 200, null, null)));
		saver.save(dir, new EngineResult(List.of(), List.of(), List.of(), new EngineResult.Replay(List.of(), List.of(probe)),
				List.of(), List.of(calls)), ROLES, Set.of("role9#99"), Map.of(), Map.of("GET /api/health", 60L));
	}

	private static EngineResult.Call probe(String role, int status, String resBody) {
		return call(role, null, "probe", "GET", "/api/health", Map.of("authorization", "Bearer full-token"), null, status, JSON,
				resBody, null);
	}

	private static EngineResult.Call status(int screen, int api, int status) {
		return call("role1#11", "/s" + screen, "load", "GET", "/api/a" + api, Map.of(), null, status, JSON, null, null);
	}

	private static EngineResult.Call blocked(int screen) {
		return call("role1#11", "/s" + screen, "load", "GET", "/api/a1", Map.of(), null, 0, Map.of(), null, "EXCLUDED");
	}

	/** 화면 /s1의 번호는 1, API /api/a1의 번호는 1001 */
	private void saveLinks(int screenCount, EngineResult.Call... calls) {
		Map<String, Long> screenIds = new HashMap<>();
		IntStream.rangeClosed(1, screenCount).forEach(i -> screenIds.put("/s" + i, (long) i));
		Map<String, Long> endpointIds = new HashMap<>();
		IntStream.rangeClosed(1, 20).forEach(i -> endpointIds.put("GET /api/a" + i, 1000L + i));
		saver.save(dir, new EngineResult(List.of(), List.of(), List.of(), NO_REPLAY, List.of(calls), List.of()), ROLES, Set.of(), screenIds, endpointIds);
	}

	private void save(List<EngineResult.Call> calls, EngineResult.Call... picked) {
		List<EngineResult.Api> apis = new ArrayList<>();
		for (EngineResult.Call call : picked) {
			// 견본에는 엔진처럼 잘린 토큰을 넣고 시각은 비움
			EngineResult.Call sample = new EngineResult.Call(call.role(), call.page(), call.action(), call.method(), call.url(),
					Map.of("authorization", "Bearer fu…"), call.postData(), call.status(), call.resHeaders(), call.resBody(),
					call.blockReason(), null, null, null, null);
			apis.add(new EngineResult.Api(call.method() + " /api/documents/{id}", call.method(), HOST, "/api/documents/{id}",
					null, null, null, null, null, List.of(sample)));
		}
		saver.save(dir, new EngineResult(apis, List.of(), List.of(), NO_REPLAY, calls, List.of()), ROLES, Set.of("role9#99"), Map.of("/documents/{id}", 70L),
				Map.of("GET /api/documents/{id}", 50L, "PUT /api/documents/{id}", 51L));
	}

	private static EngineResult.Call get(String role, String page, String action, String path, String resBody) {
		return call(role, page, action, "GET", path, Map.of("authorization", "Bearer full-token"), null, 200, JSON, resBody, null);
	}

	private static EngineResult.Call call(String role, String page, String action, String method, String path,
			Map<String, String> reqHeaders, String postData, int status, Map<String, String> resHeaders, String resBody,
			String blockReason) {
		return new EngineResult.Call(role, page, action, method, HOST + path, reqHeaders, postData, status, resHeaders, resBody,
				blockReason, 1_000_000L, null, null, null);
	}
}
