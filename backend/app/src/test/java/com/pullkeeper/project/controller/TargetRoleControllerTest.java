package com.pullkeeper.project.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import com.pullkeeper.auth.security.CurrentUserResolver;
import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.common.exception.GlobalExceptionHandler;
import com.pullkeeper.project.ProjectErrorCode;
import com.pullkeeper.project.dto.ProjectIdResponse;
import com.pullkeeper.project.dto.TargetRoleListResponse;
import com.pullkeeper.project.dto.TargetRoleSaveRequest;
import com.pullkeeper.project.entity.TargetAccount;
import com.pullkeeper.project.entity.TargetRole;
import com.pullkeeper.project.service.TargetRoleReader.RoleAccounts;
import com.pullkeeper.project.service.TargetRoleSaveService;
import com.pullkeeper.project.service.TargetRoleService;
import java.nio.charset.StandardCharsets;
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

/** 스프링 서버와 DB 없이 PROJ-006, 007의 상태 코드와 응답 모양만 확인 */
class TargetRoleControllerTest {

	private static final Long ME = 7L;
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final TargetRoleService service = mock(TargetRoleService.class);
	private final TargetRoleSaveService saveService = mock(TargetRoleSaveService.class);
	private final UserRepository users = mock(UserRepository.class);
	private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new TargetRoleController(service, saveService))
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

		assertResponse(get("/projects/10/roles"), 200, """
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
		assertResponse(get("/projects/99/roles"), 404,
				"{\"error\":{\"code\":\"PROJECT_NOT_FOUND\",\"message\":\"프로젝트를 찾을 수 없습니다.\"}}");
	}

	private static RequestBuilder save(String account) {
		return put("/projects/10/roles").contentType(MediaType.APPLICATION_JSON)
				.content("{\"roles\":[{\"roleId\":5,\"displayName\":\"관리자\",\"accounts\":[" + account + "]}]}");
	}

	@Test
	@DisplayName("PROJ-006: 비밀번호를 보내지 않은 있던 계정도 저장하고 200과 프로젝트 번호를 준다")
	void saves() throws Exception {
		when(saveService.save(10L, new TargetRoleSaveRequest(List.of(new TargetRoleSaveRequest.Role(5L, "관리자",
				List.of(new TargetRoleSaveRequest.Account(20L, "admin", false, "admin01", null))))), ME))
				.thenReturn(new ProjectIdResponse(10L));
		assertResponse(save("{\"accountId\":20,\"alias\":\"admin\",\"loginId\":\"admin01\",\"isDisposable\":false}"), 200,
				"{\"data\":{\"projectId\":10}}");
	}

	@Test
	@DisplayName("PROJ-006: 새 계정에 비밀번호가 없으면 400이고 어느 칸인지 알려 준다")
	void requiresPasswordForNewAccount() throws Exception {
		assertResponse(save("{\"alias\":\"admin\",\"loginId\":\"admin01\",\"isDisposable\":false}"), 400,
				"{\"error\":{\"code\":\"VALIDATION_ERROR\",\"message\":\"roles[0].accounts[0].password: 비밀번호를 입력하세요.\"}}");
		verifyNoInteractions(saveService);
	}
}
