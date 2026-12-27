package com.pullkeeper.project;

import com.pullkeeper.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

/** 프로젝트, 역할, 테스트 계정 에러 */
@Getter
@Accessors(fluent = true)
@RequiredArgsConstructor
public enum ProjectErrorCode implements ErrorCode {

	DUPLICATED_NAME(400, "직급 이름이나 계정 별칭이 겹칩니다."),
	INVALID_TARGET_URL(400, "http:// 또는 https://로 시작하는 주소를 입력하세요."),
	/** 없는 프로젝트와 내가 만들지 않은 프로젝트를 구분하지 않는다 */
	PROJECT_NOT_FOUND(404, "프로젝트를 찾을 수 없습니다."),
	ROLE_NOT_FOUND(404, "역할을 찾을 수 없습니다."),
	ACCOUNT_NOT_FOUND(404, "계정을 찾을 수 없습니다.");

	private final int status;
	private final String message;
}
