package com.pullkeeper.crawl.dto;

import com.pullkeeper.crawl.entity.CrawlRunStatus;
import java.time.LocalDateTime;

public record CrawlStartResponse(Long crawlRunId, CrawlRunStatus status, LocalDateTime createdAt) {
}
