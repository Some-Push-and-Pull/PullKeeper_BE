package com.pullkeeper.view.service;

/** 엔진 결과를 저장하지 못한 이유. 문구가 그대로 화면에 나가므로 비밀번호나 서버 경로를 넣지 않음 */
public class ResultSaveException extends IllegalStateException {

	ResultSaveException(String message) {
		super(message);
	}

	ResultSaveException(String message, Throwable cause) {
		super(message, cause);
	}
}
