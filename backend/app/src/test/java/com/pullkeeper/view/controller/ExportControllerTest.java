package com.pullkeeper.view.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import com.pullkeeper.auth.security.CurrentUserResolver;
import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.common.exception.GlobalExceptionHandler;
import com.pullkeeper.crawl.CrawlErrorCode;
import com.pullkeeper.view.dto.ExportFile;
import com.pullkeeper.view.service.EndpointExportService;
import com.pullkeeper.view.service.PostmanExportService;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** 스프링 서버와 DB 없이 VIEW-011과 012의 상태 코드와 파일 응답 모양만 확인 */
class ExportControllerTest {

	private static final Long ME = 7L;

	private final EndpointExportService endpointService = mock(EndpointExportService.class);
	private final PostmanExportService service = mock(PostmanExportService.class);
	private final UserRepository users = mock(UserRepository.class);
	private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ExportController(endpointService, service))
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
		return mvc.perform(get("/crawl-runs/11/exports/postman")).andReturn().getResponse();
	}

	@Test
	@DisplayName("data로 감싸지 않은 파일과 인코딩한 이름을 준다")
	void downloads() throws Exception {
		when(service.export(11L, ME)).thenReturn(new ExportFile("진단.json", "{\"item\":[]}".getBytes(StandardCharsets.UTF_8)));
		MockHttpServletResponse response = call();
		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(response.getContentType()).isEqualTo("application/json");
		assertThat(response.getHeader("Content-Disposition")).isEqualTo("attachment; filename*=UTF-8''%EC%A7%84%EB%8B%A8.json");
		assertThat(response.getContentAsString(StandardCharsets.UTF_8)).isEqualTo("{\"item\":[]}");
	}

	@Test
	@DisplayName("API 목록은 엑셀 형식의 파일로 준다")
	void downloadsExcel() throws Exception {
		when(endpointService.export(11L, ME)).thenReturn(new ExportFile("목록.xlsx", new byte[] {1, 2}));
		MockHttpServletResponse response = mvc.perform(get("/crawl-runs/11/exports/endpoints")).andReturn().getResponse();
		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(response.getContentType()).isEqualTo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
		assertThat(response.getHeader("Content-Disposition")).isEqualTo("attachment; filename*=UTF-8''%EB%AA%A9%EB%A1%9D.xlsx");
		assertThat(response.getContentAsByteArray()).containsExactly(1, 2);
	}

	@ParameterizedTest
	@EnumSource(value = CrawlErrorCode.class, names = {"RUN_NOT_FOUND", "RUN_NOT_DONE"})
	@DisplayName("없거나 남의 실행은 404, 끝나지 않은 실행은 409이고 파일이 아니라 오류를 준다")
	void rejects(CrawlErrorCode code) throws Exception {
		when(service.export(11L, ME)).thenThrow(new BusinessException(code, "runId=11"));
		MockHttpServletResponse response = call();
		assertThat(response.getStatus()).isEqualTo(code == CrawlErrorCode.RUN_NOT_FOUND ? 404 : 409);
		assertThat(response.getHeader("Content-Disposition")).isNull();
		assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains(code.name());
	}
}
