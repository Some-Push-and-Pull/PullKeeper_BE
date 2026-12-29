package com.pullkeeper.project.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import com.pullkeeper.auth.security.CurrentUserResolver;
import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.common.exception.GlobalExceptionHandler;
import com.pullkeeper.project.ProjectErrorCode;
import com.pullkeeper.project.dto.ProjectIdResponse;
import com.pullkeeper.project.dto.ProjectListResponse;
import com.pullkeeper.project.dto.ProjectResponse;
import com.pullkeeper.project.dto.ProjectUpdateRequest;
import com.pullkeeper.project.entity.RunMode;
import com.pullkeeper.project.service.ProjectService;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 스프링 서버와 DB 없이 PROJ-001 ~ 004의 상태 코드와 응답 모양만 확인 */
class ProjectControllerTest {

	private static final Long ME = 7L;
	private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 29, 10, 0);
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final ProjectService service = mock(ProjectService.class);
	private final UserRepository users = mock(UserRepository.class);
	private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ProjectController(service))
			.setCustomArgumentResolvers(new CurrentUserResolver(users))
			.setControllerAdvice(new GlobalExceptionHandler()).build();

	@BeforeEach
	void login() {
		when(users.findByPublicId("public-1"))
				.thenReturn(Optional.of(User.builder().id(ME).publicId("public-1").build()));
		SecurityContextHolder.getContext()
				.setAuthentication(UsernamePasswordAuthenticationToken.authenticated("public-1", null, List.of()));
	}

	@AfterEach
	void logout() {
		SecurityContextHolder.clearContext();
	}

	private void assertResponse(RequestBuilder request, int status, String body) throws Exception {
		MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
		assertThat(response.getStatus()).isEqualTo(status);
		JsonNode actual = JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8));
		assertThat(actual).isEqualTo(JSON.readTree(body));
	}

	private static RequestBuilder create(String name, String mode) {
		return post("/projects").contentType(MediaType.APPLICATION_JSON).content("""
				{"name":"%s","targetBaseUrl":"http://a.test","excludedPaths":[],"defaultRunMode":"%s","roles":[
				 {"displayName":"관리자","accounts":[
				  {"alias":"admin","loginId":"admin01","password":"Dummy-pass-01","isDisposable":false}]}]}
				""".formatted(name, mode));
	}

	@Test
	@DisplayName("PROJ-001: 만들면 201과 프로젝트 번호만 준다")
	void creates() throws Exception {
		when(service.create(any(), eq(ME))).thenReturn(new ProjectIdResponse(10L));
		assertResponse(create("PushMe 진단", "SAFE"), 201, "{\"data\":{\"projectId\":10}}");
	}

	@Test
	@DisplayName("PROJ-001: 입력이 틀리면 400이고 서비스를 부르지 않는다. 칸 이름은 문구 앞에 붙는다")
	void rejectsInvalidInput() throws Exception {
		assertResponse(create("p".repeat(101), "SAFE"), 400,
				"{\"error\":{\"code\":\"VALIDATION_ERROR\",\"message\":\"name: 100자까지 쓸 수 있습니다.\"}}");
		assertThat(mvc.perform(create("p", "UNKNOWN")).andReturn().getResponse().getStatus()).isEqualTo(400);
		verifyNoInteractions(service);
	}

	@Test
	@DisplayName("PROJ-002: 실행한 적이 없는 프로젝트의 latestRun은 빠지지 않고 null로 나온다")
	void lists() throws Exception {
		when(service.list(ME)).thenReturn(new ProjectListResponse(List.of(
				new ProjectListResponse.Item(10L, "p", "http://a.test", null, null, AT))));
		assertResponse(get("/projects"), 200, """
				{"data":{"projects":[{"projectId":10,"name":"p","targetBaseUrl":"http://a.test",
				 "currentCrawlRunId":null,"latestRun":null,"createdAt":"2026-12-29T10:00:00"}]}}
				""");
	}

	@Test
	@DisplayName("PROJ-003: 프로젝트 정보만 나오고 만든 회원의 내부 번호는 없다")
	void shows() throws Exception {
		when(service.get(10L, ME)).thenReturn(new ProjectResponse(10L, "p", "http://a.test", List.of("/admin/*"),
				RunMode.SAFE, 3L, AT, AT));
		assertResponse(get("/projects/10"), 200, """
				{"data":{"projectId":10,"name":"p","targetBaseUrl":"http://a.test","excludedPaths":["/admin/*"],
				 "defaultRunMode":"SAFE","currentCrawlRunId":3,
				 "createdAt":"2026-12-29T10:00:00","updatedAt":"2026-12-29T10:00:00"}}
				""");
	}

	@Test
	@DisplayName("PROJ-003: 볼 수 없는 프로젝트는 403이 아니라 404다")
	void hidesOthers() throws Exception {
		when(service.get(99L, ME)).thenThrow(new BusinessException(ProjectErrorCode.PROJECT_NOT_FOUND));
		assertResponse(get("/projects/99"), 404,
				"{\"error\":{\"code\":\"PROJECT_NOT_FOUND\",\"message\":\"프로젝트를 찾을 수 없습니다.\"}}");
	}

	private static RequestBuilder update(String body) {
		return patch("/projects/10").contentType(MediaType.APPLICATION_JSON).content(body);
	}

	@Test
	@DisplayName("PROJ-004: 보낸 칸만 서비스에 넘기고 200과 프로젝트 번호를 준다")
	void updates() throws Exception {
		when(service.update(10L, new ProjectUpdateRequest(null, null, List.of("/admin/backup"), null), ME))
				.thenReturn(new ProjectIdResponse(10L));
		assertResponse(update("{\"excludedPaths\":[\"/admin/backup\"]}"), 200, "{\"data\":{\"projectId\":10}}");
	}

	@Test
	@DisplayName("PROJ-004: 이름이 비었으면 400이고 서비스를 부르지 않는다")
	void rejectsBlankNameOnUpdate() throws Exception {
		assertResponse(update("{\"name\":\" \"}"), 400,
				"{\"error\":{\"code\":\"VALIDATION_ERROR\",\"message\":\"name: 프로젝트 이름을 입력하세요.\"}}");
		verifyNoInteractions(service);
	}
}
