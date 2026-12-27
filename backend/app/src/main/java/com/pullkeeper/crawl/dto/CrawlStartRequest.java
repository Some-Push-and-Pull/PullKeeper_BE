package com.pullkeeper.crawl.dto;

/** CRAWL-001 요청. 값이 틀리면 INVALID_MODE로 답해야 해서 mode를 글자로 받아 서비스에서 확인한다 */
public record CrawlStartRequest(String mode, String confirmedTargetUrl) {
}
