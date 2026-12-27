package com.pullkeeper.project.dto;

import com.pullkeeper.project.entity.Project;
import com.pullkeeper.project.entity.RunMode;
import java.time.LocalDateTime;
import java.util.List;

/** PROJ-003 응답 */
public record ProjectResponse(Long projectId, String name, String targetBaseUrl, List<String> excludedPaths,
		RunMode defaultRunMode, Long currentCrawlRunId, LocalDateTime createdAt, LocalDateTime updatedAt) {

	public static ProjectResponse of(Project p) {
		return new ProjectResponse(p.getId(), p.getName(), p.getTargetBaseUrl(),
				p.getExcludedPaths() == null ? List.of() : p.getExcludedPaths(),
				p.getDefaultRunMode(), p.getCurrentCrawlRunId(), p.getCreatedAt(), p.getUpdatedAt());
	}
}
