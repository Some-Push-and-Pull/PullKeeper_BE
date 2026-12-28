package com.pullkeeper.view;

import com.pullkeeper.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

/** API 시각화 에러 */
@Getter
@Accessors(fluent = true)
@RequiredArgsConstructor
public enum ViewErrorCode implements ErrorCode {

	SCREEN_NOT_FOUND(404, "화면을 찾을 수 없습니다."),
	CAPTURE_NOT_FOUND(404, "화면 사진을 찾을 수 없습니다."),
	ENDPOINT_NOT_FOUND(404, "API를 찾을 수 없습니다."),
	SCREEN_LABEL_DUPLICATED(409, "이미 쓰고 있는 이름입니다.");

	private final int status;
	private final String message;
}
