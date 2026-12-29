package com.pullkeeper.auth;

import com.pullkeeper.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

/** 로그인과 회원 에러 */
@Getter
@Accessors(fluent = true)
@RequiredArgsConstructor
public enum AuthErrorCode implements ErrorCode {

	/** 이메일이 겹치는 것은 알리지 않으므로 아이디용만 둠 (1.2.2) */
	LOGIN_ID_DUPLICATED(409, "이미 쓰는 아이디입니다."),
	/** 없는 아이디와 틀린 비밀번호를 구분하지 않음 (1.1.2) */
	INVALID_CREDENTIALS(401, "아이디 또는 비밀번호가 올바르지 않습니다."),
	ACCOUNT_LOCKED(423, "계정이 잠겼습니다. 15분 뒤에 다시 시도하세요."),
	/** 만료됐거나, 이미 썼거나, 없는 재설정 토큰. 어느 쪽인지 구분하지 않음 (1.1.5) */
	INVALID_TOKEN(400, "링크가 만료되었거나 이미 쓴 링크입니다.");

	private final int status;
	private final String message;
}
