package com.pullkeeper.common.response;

import com.pullkeeper.common.exception.ErrorCode;

/** 실패 응답 { "error": { "code", "message" } } (C.4) */
public record ErrorResponse(Detail error) {

	public record Detail(String code, String message) {
	}

	public static ErrorResponse of(ErrorCode code) {
		return of(code, code.message());
	}

	/** 어느 칸이 잘못됐는지 알려 줄 때만 문구를 바꿔 쓴다 */
	public static ErrorResponse of(ErrorCode code, String message) {
		return new ErrorResponse(new Detail(code.name(), message));
	}
}
