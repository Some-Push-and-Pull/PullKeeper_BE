package com.pullkeeper.crawl.service;

/** 실행이 실패로 끝난 이유. 문구가 그대로 화면에 나가므로 비밀번호나 서버 경로를 넣지 않는다 */
class CrawlFailedException extends RuntimeException {

	CrawlFailedException(String message) {
		super(message);
	}
}
