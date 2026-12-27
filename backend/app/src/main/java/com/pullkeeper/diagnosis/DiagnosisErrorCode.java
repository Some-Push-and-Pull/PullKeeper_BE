package com.pullkeeper.diagnosis;

import com.pullkeeper.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

/** 수동 진단과 자동 진단 에러. 명세(5장)가 나오면 맞춘다 */
@Getter
@Accessors(fluent = true)
@RequiredArgsConstructor
public enum DiagnosisErrorCode implements ErrorCode {

	MANUAL_REQUEST_NOT_FOUND(404, "담은 API를 찾을 수 없습니다."),
	MANUAL_SEND_NOT_FOUND(404, "보낸 기록을 찾을 수 없습니다."),
	/** 한 번도 보내지 않은 API에 판정을 적으려고 할 때 (DIAG-007) */
	NOT_SENT_YET(409, "요청을 보낸 뒤에 판정할 수 있습니다.");

	private final int status;
	private final String message;
}
