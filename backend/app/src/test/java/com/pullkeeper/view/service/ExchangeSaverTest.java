package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.when;

import com.pullkeeper.view.entity.BlockReason;
import com.pullkeeper.view.entity.BodyType;
import com.pullkeeper.view.entity.Exchange;
import com.pullkeeper.view.entity.ScreenEndpoint;
import com.pullkeeper.view.entity.TriggerKind;
import com.pullkeeper.view.repository.ExchangeRepository;
import com.pullkeeper.view.repository.ScreenEndpointRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

	@TempDir Path dir;
	@Mock ExchangeRepository exchanges;
	@Mock ScreenEndpointRepository screenEndpoints;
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
		saver.save(dir, new EngineResult(apis, List.of(), null, calls), ROLES, Set.of("role9#99"), Map.of("/documents/{id}", 70L),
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
