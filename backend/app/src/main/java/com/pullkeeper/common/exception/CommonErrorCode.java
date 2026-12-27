package com.pullkeeper.common.exception;

import lombok.RequiredArgsConstructor;
import lombok.Getter;
import lombok.experimental.Accessors;

/** 여러 모듈이 함께 쓰는 에러 */
@Getter
@Accessors(fluent = true)
@RequiredArgsConstructor
public enum CommonErrorCode implements ErrorCode {

	VALIDATION_ERROR(400, "입력값이 올바르지 않습니다."),
	UNAUTHORIZED(401, "로그인이 필요합니다."),
	FORBIDDEN(403, "권한이 없습니다."),
	NOT_FOUND(404, "찾을 수 없습니다."),
	METHOD_NOT_ALLOWED(405, "지원하지 않는 요청입니다."),
	UNSUPPORTED_MEDIA_TYPE(415, "지원하지 않는 형식입니다."),
	INTERNAL_ERROR(500, "잠시 후 다시 시도하세요.");

	private final int status;
	private final String message;
}
