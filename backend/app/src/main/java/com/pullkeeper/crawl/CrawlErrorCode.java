package com.pullkeeper.crawl;

import com.pullkeeper.common.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

/** 구조 파악 에러 */
@Getter
@Accessors(fluent = true)
@RequiredArgsConstructor
public enum CrawlErrorCode implements ErrorCode {

	INVALID_MODE(400, "실행 모드를 골라 주세요."),
	TARGET_NOT_CONFIRMED(400, "대상 주소를 다시 확인해 주세요."),
	TARGET_NOT_RUNNABLE(400, "실행이 허용되지 않은 웹입니다."),
	RUN_NOT_FOUND(404, "실행을 찾을 수 없습니다."),
	RUN_ALREADY_ACTIVE(409, "이미 진행 중인 구조 파악이 있습니다."),
	RUN_NOT_DONE(409, "아직 구조 파악이 끝나지 않았습니다."),
	ACCOUNT_REQUIRED(409, "역할마다 테스트 계정을 등록해 주세요.");

	private final int status;
	private final String message;
}
