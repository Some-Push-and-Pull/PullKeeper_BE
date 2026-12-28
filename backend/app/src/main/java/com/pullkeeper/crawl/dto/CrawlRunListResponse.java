package com.pullkeeper.crawl.dto;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.entity.CrawlRunStatus;
import com.pullkeeper.crawl.repository.CrawlRunRepository.RunWithTotals;
import com.pullkeeper.project.entity.RunMode;
import java.time.LocalDateTime;
import java.util.List;

/** CRAWL-002 응답. 최근 실행이 맨 위다 */
public record CrawlRunListResponse(List<Item> runs) {

	public record Item(Long crawlRunId, CrawlRunStatus status, RunMode mode, LocalDateTime createdAt,
			LocalDateTime startedAt, LocalDateTime finishedAt, String requestedBy, String errorMessage,
			Long screenTotal, Long endpointTotal) {

		/** 화면 수와 API 수는 완료된 실행에만 있다 */
		public static Item of(RunWithTotals row, String requestedBy) {
			CrawlRun r = row.run();
			boolean done = r.getStatus() == CrawlRunStatus.DONE;
			return new Item(r.getId(), r.getStatus(), r.getRunMode(), r.getCreatedAt(), r.getStartedAt(),
					r.getFinishedAt(), requestedBy, r.getErrorMessage(),
					done ? row.screenTotal() : null, done ? row.endpointTotal() : null);
		}
	}
}
