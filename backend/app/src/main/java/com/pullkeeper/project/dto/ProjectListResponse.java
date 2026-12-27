package com.pullkeeper.project.dto;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.entity.CrawlRunStatus;
import com.pullkeeper.project.entity.Project;
import java.time.LocalDateTime;
import java.util.List;

/** PROJ-002 응답 */
public record ProjectListResponse(List<Item> projects) {

	public record Item(Long projectId, String name, String targetBaseUrl, Long currentCrawlRunId,
			LatestRun latestRun, LocalDateTime createdAt) {

		public static Item of(Project project, CrawlRun run) {
			return new Item(project.getId(), project.getName(), project.getTargetBaseUrl(),
					project.getCurrentCrawlRunId(),
					run == null ? null : new LatestRun(run.getId(), run.getStatus(), run.getCreatedAt()),
					project.getCreatedAt());
		}
	}

	public record LatestRun(Long crawlRunId, CrawlRunStatus status, LocalDateTime createdAt) {
	}
}
