package com.pullkeeper.auth.controller;

import com.pullkeeper.auth.dto.MeResponse;
import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.security.CurrentUser;
import com.pullkeeper.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "계정")
@RestController
@RequestMapping("/users")
public class UserController {

	/** 회원은 @CurrentUser가 이미 DB에서 찾아 넘겨주므로 다시 조회하지 않음 */
	@Operation(summary = "AUTH-005 내 정보 보기")
	@GetMapping("/me")
	public ApiResponse<MeResponse> me(@CurrentUser User me) {
		return ApiResponse.ok(MeResponse.of(me));
	}
}
