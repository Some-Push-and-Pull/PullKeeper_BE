package com.pullkeeper.crawl.dto;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.entity.CrawlRunStatus;
import com.pullkeeper.project.entity.RunMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** CRAWL-003 응답. 엔진 파일을 열지 않고 crawl_runs에 저장한 값만 쓴다 */
public record CrawlRunResponse(Long crawlRunId, Long projectId, CrawlRunStatus status, RunMode mode,
		Integer queuePosition, Progress progress, Object blockedHosts, String errorMessage,
		LocalDateTime createdAt, LocalDateTime startedAt, LocalDateTime finishedAt) {

	public record Progress(Object phase, long elapsedSec, Object roles) {
	}

	/** 첫 진행 상황을 받기 전에는 progress가 null이다 */
	public static CrawlRunResponse of(CrawlRun r, Integer queuePosition) {
		Map<String, Object> saved = r.getProgressJson();
		Progress progress = null;
		if (saved != null) {
			LocalDateTime end = r.getFinishedAt() != null ? r.getFinishedAt() : LocalDateTime.now();
			progress = new Progress(saved.get("phase"), Math.max(0, Duration.between(r.getStartedAt(), end).toSeconds()),
					saved.get("roles"));
		}
		return new CrawlRunResponse(r.getId(), r.getProjectId(), r.getStatus(), r.getRunMode(), queuePosition, progress,
				saved == null ? List.of() : saved.getOrDefault("blockedHosts", List.of()), r.getErrorMessage(),
				r.getCreatedAt(), r.getStartedAt(), r.getFinishedAt());
	}
}
