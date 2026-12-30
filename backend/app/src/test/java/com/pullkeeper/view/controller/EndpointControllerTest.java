package com.pullkeeper.view.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import com.pullkeeper.auth.security.CurrentUserResolver;
import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.common.exception.ErrorCode;
import com.pullkeeper.common.exception.GlobalExceptionHandler;
import com.pullkeeper.crawl.CrawlErrorCode;
import com.pullkeeper.project.ProjectErrorCode;
import com.pullkeeper.view.ViewErrorCode;
import com.pullkeeper.view.dto.EndpointDetailResponse;
import com.pullkeeper.view.dto.EndpointDetailResponse.Call;
import com.pullkeeper.view.dto.EndpointDetailResponse.Param;
import com.pullkeeper.view.dto.EndpointListResponse;
import com.pullkeeper.view.dto.EndpointListResponse.Access;
import com.pullkeeper.view.dto.EndpointListResponse.Item;
import com.pullkeeper.view.dto.EndpointListResponse.RecordState;
import com.pullkeeper.view.entity.AccessResult;
import com.pullkeeper.view.entity.BodyType;
import com.pullkeeper.view.entity.CollectSource;
import com.pullkeeper.view.entity.ExchangeKind;
import com.pullkeeper.view.entity.ParamLocation;
import com.pullkeeper.view.entity.Suspicion;
import com.pullkeeper.view.service.EndpointDetailService;
import com.pullkeeper.view.service.EndpointListService;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

/** 스프링 서버와 DB 없이 VIEW-007과 VIEW-008의 상태 코드와 응답 모양만 확인 */
class EndpointControllerTest {

	private static final Long ME = 7L;
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final EndpointListService service = mock(EndpointListService.class);
	private final EndpointDetailService detailService = mock(EndpointDetailService.class);
	private final UserRepository users = mock(UserRepository.class);
	private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new EndpointController(service, detailService))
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

	private MockHttpServletResponse call() throws Exception {
		return call("/crawl-runs/11/endpoints");
	}

	private MockHttpServletResponse call(String url) throws Exception {
		return mvc.perform(get(url)).andReturn().getResponse();
	}

	private static void assertError(MockHttpServletResponse response, int status, String code) throws Exception {
		assertThat(response.getStatus()).isEqualTo(status);
		assertThat(JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8)).at("/error/code").asString())
				.isEqualTo(code);
	}

	@Test
	@DisplayName("명세의 칸만 나오고, 대상 웹의 403은 200 응답 안의 판정으로 나온다")
	void shape() throws Exception {
		when(service.list(11L, ME)).thenReturn(new EndpointListResponse(List.of(new Item(501L, "GET", "target.test:8080",
				"/api/documents/{id}", "/documents", "documents/~id#1", false, RecordState.FULL,
				List.of(CollectSource.BROWSER), List.of("id"), List.of(101L),
				List.of(new Access(5L, AccessResult.ALLOWED, null, Suspicion.NONE),
						new Access(7L, AccessResult.FORBIDDEN, null, Suspicion.NONE))))));

		MockHttpServletResponse response = call();
		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8))).isEqualTo(JSON.readTree("""
				{"data":{"endpoints":[{"endpointId":501,"method":"GET","host":"target.test:8080",
				 "pathTemplate":"/api/documents/{id}","folderPath":"/documents","sortKey":"documents/~id#1",
				 "isCommon":false,"recordState":"FULL","sources":["BROWSER"],"paramNames":["id"],"screenIds":[101],
				 "access":[{"roleId":5,"result":"ALLOWED","unknownReason":null,"suspicion":"NONE"},
				  {"roleId":7,"result":"FORBIDDEN","unknownReason":null,"suspicion":"NONE"}]}]}}
				"""));
	}

	@ParameterizedTest
	@CsvSource({ "RUN_NOT_FOUND, 404", "RUN_NOT_DONE, 409" })
	@DisplayName("남의 실행은 403이 아니라 404, 끝나지 않은 실행은 409다")
	void errors(CrawlErrorCode code, int status) throws Exception {
		when(service.list(11L, ME)).thenThrow(new BusinessException(code));
		assertError(call(), status, code.name());
	}

	@Test
	@DisplayName("API 상세는 명세의 칸만 나오고, 대상 웹의 403은 200 응답 안의 statusCode로 나온다")
	void detailShape() throws Exception {
		Call call = new Call(9001L, ExchangeKind.CROSS_REPLAY, "사원 A", "http://target.test:8080/api/documents/3", null,
				Map.of("Authorization", "Bearer dummy"), BodyType.NONE, null, 403, 18,
				Map.of("Content-Type", "application/json"), "application/json", 64, "{\"message\":\"no\"}", false, null,
				LocalDateTime.of(2026, 12, 28, 10, 18, 40));
		when(detailService.get(501L, 7L, ME)).thenReturn(new EndpointDetailResponse(501L, "GET", "target.test:8080",
				"/api/documents/{id}", List.of(new Param(ParamLocation.PATH, "id", "number", true, "3")),
				new Access(7L, AccessResult.FORBIDDEN, null, Suspicion.NONE), List.of(call)));

		MockHttpServletResponse response = call("/endpoints/501?roleId=7");
		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8))).isEqualTo(JSON.readTree("""
				{"data":{"endpointId":501,"method":"GET","host":"target.test:8080","pathTemplate":"/api/documents/{id}",
				 "params":[{"location":"PATH","name":"id","valueType":"number","isRequired":true,"exampleValue":"3"}],
				 "access":{"roleId":7,"result":"FORBIDDEN","unknownReason":null,"suspicion":"NONE"},
				 "exchanges":[{"exchangeId":9001,"kind":"CROSS_REPLAY","accountAlias":"사원 A",
				  "url":"http://target.test:8080/api/documents/3","pageUrl":null,
				  "reqHeaders":{"Authorization":"Bearer dummy"},"reqBodyType":"NONE","reqBody":null,"statusCode":403,
				  "timeMs":18,"resHeaders":{"Content-Type":"application/json"},"resContentType":"application/json",
				  "resSizeBytes":64,"resBody":"{\\"message\\":\\"no\\"}","resTruncated":false,"blockReason":null,
				  "recordedAt":"2026-12-28T10:18:40"}]}}
				"""));
	}

	@Test
	@DisplayName("API 상세에서 역할을 안 보내거나 숫자가 아니면 400, 남의 API와 다른 프로젝트의 역할은 404다")
	void detailErrors() throws Exception {
		assertError(call("/endpoints/501"), 400, "VALIDATION_ERROR");
		assertError(call("/endpoints/501?roleId=staff"), 400, "VALIDATION_ERROR");
		for (ErrorCode code : List.of(ViewErrorCode.ENDPOINT_NOT_FOUND, ProjectErrorCode.ROLE_NOT_FOUND)) {
			when(detailService.get(501L, 7L, ME)).thenThrow(new BusinessException(code)).thenReturn(null);
			assertError(call("/endpoints/501?roleId=7"), 404, code.name());
			Mockito.reset(detailService);
		}
	}
}
