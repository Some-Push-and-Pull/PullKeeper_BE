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
	LOGIN_ID_DUPLICATED(409, "이미 쓰는 아이디입니다.");

	private final int status;
	private final String message;
}
