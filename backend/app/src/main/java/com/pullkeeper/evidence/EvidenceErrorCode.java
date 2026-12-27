package com.pullkeeper.evidence;

import com.pullkeeper.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

/** 증적 관리 에러. 명세(6장)가 나오면 맞춘다 */
@Getter
@Accessors(fluent = true)
@RequiredArgsConstructor
public enum EvidenceErrorCode implements ErrorCode {

	EVIDENCE_NOT_FOUND(404, "증적을 찾을 수 없습니다.");

	private final int status;
	private final String message;
}
