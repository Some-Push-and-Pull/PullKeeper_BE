package com.pullkeeper.report;

import com.pullkeeper.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

/** 보고서 에러. 명세(7장)가 나오면 맞춘다 */
@Getter
@Accessors(fluent = true)
@RequiredArgsConstructor
public enum ReportErrorCode implements ErrorCode {

	REPORT_NOT_FOUND(404, "보고서를 찾을 수 없습니다.");

	private final int status;
	private final String message;
}
