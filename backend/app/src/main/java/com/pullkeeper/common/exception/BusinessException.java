package com.pullkeeper.common.exception;

import lombok.Getter;

/**
 * 업무 규칙에 어긋날 때 던지는 예외. 모든 모듈이 이것 하나만 쓴다.
 * 예: throw new BusinessException(ProjectErrorCode.PROJECT_NOT_FOUND, "projectId=" + id);
 */
@Getter
public class BusinessException extends RuntimeException {

	private final ErrorCode errorCode;

	public BusinessException(ErrorCode errorCode) {
		this(errorCode, null);
	}

	/** @param detail 서버 로그에만 남는다. 응답에는 나가지 않는다. 비밀번호와 토큰을 넣지 않는다 */
	public BusinessException(ErrorCode errorCode, String detail) {
		super(detail);
		this.errorCode = errorCode;
	}
}
