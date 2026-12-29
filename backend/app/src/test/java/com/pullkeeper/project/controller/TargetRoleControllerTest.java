package com.pullkeeper.project.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import com.pullkeeper.auth.security.CurrentUserResolver;
import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.common.exception.GlobalExceptionHandler;
import com.pullkeeper.project.ProjectErrorCode;
import com.pullkeeper.project.dto.TargetRoleListResponse;
import com.pullkeeper.project.entity.TargetAccount;
import com.pullkeeper.project.entity.TargetRole;
import com.pullkeeper.project.service.TargetRoleReader.RoleAccounts;
import com.pullkeeper.project.service.TargetRoleService;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 스프링 서버와 DB 없이 PROJ-007의 상태 코드와 응답 모양만 확인 */
class TargetRoleControllerTest {

	private static final Long ME = 7L;
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final TargetRoleService service = mock(TargetRoleService.class);
	private final UserRepository users = mock(UserRepository.class);
	private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new TargetRoleController(service))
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

	private void assertResponse(String url, int status, String body) throws Exception {
		MockHttpServletResponse response = mvc.perform(get(url)).andReturn().getResponse();
		assertThat(response.getStatus()).isEqualTo(status);
		JsonNode actual = JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8));
		assertThat(actual).isEqualTo(JSON.readTree(body));
	}

	@Test
	@DisplayName("명세의 칸만 나오고 비밀번호와 역할 키는 없다. 빈 값도 빠지지 않고 null로 나온다")
	void shows() throws Exception {
		TargetRole staff = TargetRole.builder().id(7L).roleKey("role3").displayName("사원").rankLevel(3).build();
		TargetRole anonymous =
				TargetRole.builder().id(8L).roleKey("anonymous").displayName("비로그인").anonymous(true).build();
		TargetAccount account = TargetAccount.builder().id(22L).targetRoleId(7L).alias("staff2")
				.loginId("staff2@example.com").disposable(true).passwordEnc(new byte[] { 1, 2, 3 }).build();
		when(service.list(10L, ME)).thenReturn(TargetRoleListResponse.of(List.of(
				new RoleAccounts(staff, List.of(account)), new RoleAccounts(anonymous, List.of()))));

		assertResponse("/projects/10/roles", 200, """
				{"data":{"roles":[
				 {"roleId":7,"rankLevel":3,"displayName":"사원","isAnonymous":false,"accounts":[
				  {"accountId":22,"alias":"staff2","loginId":"staff2@example.com","isDisposable":true,"groupName":null}]},
				 {"roleId":8,"rankLevel":null,"displayName":"비로그인","isAnonymous":true,"accounts":[]}]}}
				""");
	}

	@Test
	@DisplayName("볼 수 없는 프로젝트는 403이 아니라 404다")
	void hidesOthers() throws Exception {
		when(service.list(99L, ME)).thenThrow(new BusinessException(ProjectErrorCode.PROJECT_NOT_FOUND));
		assertResponse("/projects/99/roles", 404,
				"{\"error\":{\"code\":\"PROJECT_NOT_FOUND\",\"message\":\"프로젝트를 찾을 수 없습니다.\"}}");
	}
}
