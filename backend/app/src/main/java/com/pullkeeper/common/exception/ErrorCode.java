package com.pullkeeper.common.exception;

/**
 * 에러 코드. 모듈마다 enum을 따로 둔다 (예: ProjectErrorCode).
 * 한 파일에 모으면 여섯 명이 같은 파일을 고치게 되어 충돌이 잦다.
 */
public interface ErrorCode {

	/** 응답의 code. enum의 이름을 그대로 쓴다 */
	String name();

	int status();

	/** 화면에 그대로 보여 줄 문구 */
	String message();
}
