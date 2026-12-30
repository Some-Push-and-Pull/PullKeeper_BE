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
import com.pullkeeper.project.entity.Project;
import com.pullkeeper.project.repository.ProjectRepository;
import com.pullkeeper.view.dto.ExportFile;
import com.pullkeeper.view.entity.BlockReason;
import com.pullkeeper.view.entity.BodyType;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.Exchange;
import com.pullkeeper.view.entity.ExchangeKind;
import com.pullkeeper.view.entity.Screen;
import com.pullkeeper.view.repository.EndpointListRepository;
import com.pullkeeper.view.repository.EndpointListRepository.ScreenRow;
import com.pullkeeper.view.repository.ScreenRepository;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 스프링과 DB 없이 Postman 파일의 폴더, 요청, 응답 예시만 확인 (4.5.3). 값은 모두 더미 */
class PostmanExportServiceTest {

	private static final Long RUN = 11L;
	private static final Long ME = 1L;
	private static final LocalDateTime NOON = LocalDateTime.of(2026, 12, 28, 12, 0);

	private final CrawlRunAccess runAccess = mock(CrawlRunAccess.class);
	private final ProjectRepository projects = mock(ProjectRepository.class);
	private final EndpointListRepository repository = mock(EndpointListRepository.class);
	private final ScreenRepository screens = mock(ScreenRepository.class);
	private final ExchangeBodies bodies = mock(ExchangeBodies.class);
	private final JsonMapper json = JsonMapper.builder().build();
	private final PostmanExportService service =
			new PostmanExportService(runAccess, projects, repository, screens, bodies, json);

	@BeforeEach
	void setUp() {
		LocalDateTime started = ZonedDateTime.of(2026, 12, 28, 10, 0, 0, 0, ZoneId.of("Asia/Seoul"))
				.withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
		when(runAccess.requireDone(RUN, ME)).thenReturn(CrawlRun.builder().id(RUN).projectId(3L).resultDir("/results/run-11")
				.startedAt(started).configSnapshotJson(Map.of("targetBaseUrl", "https://a.test", "roles", List.of(
						Map.of("roleId", 8, "displayName", "비로그인", "isAnonymous", true, "accounts", List.of()),
						Map.of("roleId", 7, "rankLevel", 2, "displayName", "사원", "isAnonymous", false, "accounts", List.of()),
						Map.of("roleId", 6, "rankLevel", 1, "displayName", "관리자", "isAnonymous", false, "accounts", List.of()))))
				.build());
		when(projects.findById(3L)).thenReturn(Optional.of(Project.builder().id(3L).name("PushMe 진단").build()));
		when(screens.findByCrawlRunId(RUN)).thenReturn(List.of(screen(32, "/documents/{id}", 2), screen(31, "/documents", 1)));
	}

	private static Screen screen(long id, String template, int segments) {
		return Screen.builder().id(id).routeTemplate(template).segmentCount(segments).sortKey(template).build();
	}

	private static Endpoint endpoint(long id, String method, String host, String template) {
		return Endpoint.builder().id(id).method(method).host(host).pathTemplate(template).sortKey(template + method).build();
	}

	private static Exchange.ExchangeBuilder exchange(long id, long endpointId, long roleId, String url, Integer status) {
		return Exchange.builder().id(id).endpointId(endpointId).targetRoleId(roleId).kind(ExchangeKind.CRAWLED).url(url)
				.reqHeadersJson(Map.of()).reqBodyType(BodyType.NONE).statusCode(status).resContentType("application/json")
				.recordedAt(NOON.plusMinutes(id));
	}

	private void given(List<Endpoint> endpoints, List<ScreenRow> links, Exchange... exchanges) {
		when(repository.findEndpoints(RUN)).thenReturn(endpoints);
		when(repository.findScreens(RUN)).thenReturn(links);
		when(repository.findExchanges(RUN)).thenReturn(List.of(exchanges));
	}

	private JsonNode export() {
		return json.readTree(service.export(RUN, ME).content());
	}

	/** API 하나만 넣은 파일의 첫 번째 요청 */
	private JsonNode single(Endpoint endpoint, Exchange... exchanges) {
		given(List.of(endpoint), List.of(), exchanges);
		return export().at("/item/0/item/0");
	}

	private static List<String> texts(JsonNode array, String field) {
		return StreamSupport.stream(array.spliterator(), false).map(node -> node.path(field).asString()).toList();
	}

	@Test
	@DisplayName("API마다 폴더 하나에 한 번만 들어가고, 요청을 모으지 못한 API도 빠지지 않는다")
	void folders() {
		given(List.of(endpoint(1, "GET", "a.test", "/api/me"), endpoint(2, "GET", "a.test", "/api/documents/{id}"),
				endpoint(3, "GET", "a.test", "/api/documents"), endpoint(4, "DELETE", "b.test:8080", "/api/hidden")),
				List.of(new ScreenRow(1L, 31L), new ScreenRow(1L, 32L), new ScreenRow(2L, 32L), new ScreenRow(3L, 31L)),
				exchange(1, 1, 7, "http://a.test/api/me", 200).build());
		JsonNode file = export();
		assertThat(file.at("/info/name").asString()).isEqualTo("PushMe 진단");
		assertThat(file.at("/info/schema").asString())
				.isEqualTo("https://schema.getpostman.com/json/collection/v2.1.0/collection.json");
		assertThat(texts(file.path("item"), "name")).containsExactly("/documents", "/documents/{id}", "공통", "화면 없음");
		assertThat(StreamSupport.stream(file.path("item").spliterator(), false)
				.flatMap(folder -> texts(folder.path("item"), "name").stream()))
				.containsExactly("GET /api/documents", "GET /api/documents/{id}", "GET /api/me", "DELETE /api/hidden");
		JsonNode hidden = file.at("/item/3/item/0");
		assertThat(hidden.at("/request/method").asString()).isEqualTo("DELETE");
		assertThat(hidden.at("/request/url/raw").asString()).isEqualTo("{{baseUrl2}}/api/hidden");
		assertThat(hidden.path("response")).isEmpty();
		assertThat(texts(file.path("variable"), "key")).containsExactly("baseUrl", "baseUrl2");
		// 보낸 요청이 있으면 그 주소의 http, 없으면 대상 주소의 https
		assertThat(texts(file.path("variable"), "value")).containsExactly("http://a.test", "https://b.test:8080");
	}

	@Test
	@DisplayName("API가 하나도 없으면 폴더가 빈 파일을 준다")
	void empty() {
		given(List.of(), List.of());
		assertThat(export().path("item").isArray()).isTrue();
		assertThat(export().path("item")).isEmpty();
	}

	@Test
	@DisplayName("같은 이름의 경로 변수가 둘이면 두 번째는 :id2이고 값이 따로 들어간다")
	void sameVariables() {
		JsonNode url = single(endpoint(1, "GET", "a.test", "/api/documents/{id}/versions/{id}"),
				exchange(1, 1, 7, "http://a.test/api/documents/3/versions/7?page=1&token=dummy", 200).build()).at("/request/url");
		assertThat(url.path("raw").asString()).isEqualTo("{{baseUrl}}/api/documents/:id/versions/:id2?page=1&token={{token}}");
		assertThat(texts(url.path("variable"), "key")).containsExactly("id", "id2");
		assertThat(texts(url.path("variable"), "value")).containsExactly("3", "7");
		assertThat(texts(url.path("query"), "value")).containsExactly("1", "{{token}}");
	}

	@Test
	@DisplayName("요청은 모든 역할 중 VIEW-008 순서의 첫 번째이고, 응답 예시는 역할마다 하나씩 직급 순서다")
	void picksExchanges() {
		when(bodies.read(any(), any(), any())).thenAnswer(call -> call.getArgument(1));
		JsonNode item = single(endpoint(1, "POST", "a.test", "/api/documents"),
				exchange(1, 1, 7, "http://a.test/api/documents", 400).reqBodyType(BodyType.JSON).reqBodyFileKey("{\"no\":1}").build(),
				exchange(2, 1, 7, "http://a.test/api/documents", 201).reqBodyType(BodyType.JSON).reqBodyFileKey("{\"no\":2}")
						.resBodyFileKey("{\"id\":3").resTruncated(true).build(),
				exchange(3, 1, 6, "http://a.test/api/documents", null).blockReason(BlockReason.SAFE_MODE).build(),
				exchange(4, 1, 6, "http://a.test/api/documents", 200).kind(ExchangeKind.CROSS_REPLAY).build(),
				exchange(5, 1, 8, "http://a.test/api/documents", 200).resContentType("image/png").build());
		assertThat(item.at("/request/body/raw").asString()).isEqualTo("{\"no\":2}");
		assertThat(item.at("/request/body/options/raw/language").asString()).isEqualTo("json");
		assertThat(texts(item.path("response"), "name")).containsExactly("관리자 200", "사원 201 (앞부분만)");
		assertThat(item.at("/response/1/body").asString()).isEqualTo("{\"id\":3");
		assertThat(item.at("/response/1/status").asString()).isEqualTo("Created");
	}

	@Test
	@DisplayName("폼은 칸마다 나누고, 파일 전송은 파일 칸을 비우고 Content-Type을 뺀다")
	void forms() {
		when(bodies.read(any(), any(), any())).thenAnswer(call -> call.getArgument(1));
		JsonNode form = single(endpoint(1, "POST", "a.test", "/login"), exchange(1, 1, 7, "http://a.test/login", 302)
				.reqBodyType(BodyType.FORM).reqBodyFileKey("user=%EA%B9%80&password=[가림:비밀번호:8]").build()).at("/request/body");
		assertThat(texts(form.path("urlencoded"), "value")).containsExactly("김", "{{password}}");
		JsonNode upload = single(endpoint(1, "POST", "a.test", "/files"), exchange(1, 1, 7, "http://a.test/files", 200)
				.reqHeadersJson(Map.of("content-type", "multipart/form-data; boundary=x")).reqBodyType(BodyType.MULTIPART)
				.reqBodyFileKey("--x\r\nContent-Disposition: form-data; name=\"title\"\r\n\r\n제목\r\n--x\r\nContent-Disposition: form-data; "
						+ "name=\"file\"; filename=\"a.txt\"\r\nContent-Type: text/plain\r\n\r\n내용\r\n--x--").build()).path("request");
		assertThat(upload.path("header")).isEmpty();
		assertThat(texts(upload.at("/body/formdata"), "key")).containsExactly("title", "file");
		assertThat(texts(upload.at("/body/formdata"), "type")).containsExactly("text", "file");
		assertThat(upload.at("/body/formdata/0/value").asString()).isEqualTo("제목");
	}

	@Test
	@DisplayName("파일을 글자로 열어 실행에서 본 토큰, 쿠키, 비밀번호를 찾으면 0건이다")
	void leaksNothing() {
		when(bodies.read(any(), any(), any())).thenAnswer(call -> call.getArgument(1));
		given(List.of(endpoint(1, "POST", "a.test", "/api/login"), endpoint(2, "GET", "a.test", "/api/me"),
				endpoint(3, "GET", "a.test", "/reset/{token}")), List.of(),
				exchange(1, 1, 7, "http://a.test/api/login", 200).reqBodyType(BodyType.JSON)
						.reqBodyFileKey("{\"id\":\"kim\",\"password\":\"[가림:비밀번호:9]\"}")
						.resHeadersJson(Map.of("set-cookie", "SESSION=dummy-session-1; HttpOnly"))
						.resBodyFileKey("{\"data\":{\"accessToken\":\"dummy-access-1\",\"refreshToken\":\"dummy-refresh-1\"}}").build(),
				exchange(2, 2, 7, "http://a.test/api/me", 200)
						.reqHeadersJson(Map.of(":authority", "a.test", "host", "a.test", "authorization", "Bearer dummy-access-1",
								"cookie", "SESSION=dummy-session-1", "x-xsrf-token", "dummy-xsrf-1"))
						.resBodyFileKey("{\"debug\":\"dummy-access-1 dummy-session-1 dummy-xsrf-1\",\"name\":\"kim\"}").build(),
				exchange(3, 3, 8, "http://a.test/reset/a1b2c3d4e5f6g7h8i9j0", 200).build());
		String text = new String(service.export(RUN, ME).content(), StandardCharsets.UTF_8);
		assertThat(text).doesNotContain("dummy-", "a1b2c3d4e5f6g7h8i9j0", "가림:비밀번호", ":authority")
				.contains("Bearer {{token}}", "{{cookie}}", "{{x-xsrf-token}}", "kim");
		JsonNode variables = json.readTree(text).path("variable");
		assertThat(texts(variables, "key")).containsExactly("baseUrl", "cookie", "password", "token", "x-xsrf-token");
		assertThat(texts(variables, "value")).containsExactly("http://a.test", "", "", "", "");
	}

	@Test
	@DisplayName("파일 이름은 프로젝트 이름과 구조 파악을 시작한 한국 시각이고, 쓸 수 없는 글자는 _로 바꾼다")
	void fileName() {
		given(List.of(), List.of());
		ExportFile file = service.export(RUN, ME);
		assertThat(file.name()).isEqualTo("PushMe 진단_Postman_20261228_1000.json");
		assertThat(file.contentDisposition())
				.isEqualTo("attachment; filename*=UTF-8''PushMe%20%EC%A7%84%EB%8B%A8_Postman_20261228_1000.json");
		assertThat(ExportFile.name("a/b:c", "Postman", NOON, "json")).startsWith("a_b_c_Postman_");
	}

	@Test
	@DisplayName("남의 실행이면 아무것도 조회하지 않고 404를 그대로 알린다")
	void rejects() {
		when(runAccess.requireDone(RUN, 2L)).thenThrow(new BusinessException(CrawlErrorCode.RUN_NOT_FOUND, "runId=11"));
		assertThatThrownBy(() -> service.export(RUN, 2L)).isInstanceOfSatisfying(BusinessException.class,
				e -> assertThat(e.getErrorCode()).isEqualTo(CrawlErrorCode.RUN_NOT_FOUND));
		verifyNoInteractions(projects, repository, screens, bodies);
	}
}
