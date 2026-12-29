package com.pullkeeper.project.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

/** 진단 프로젝트. 고치는 중에 구조 파악이 끝나도 서로 옛 값으로 덮지 않게 바뀐 칸만 저장 */
@DynamicUpdate
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "projects")
public class Project {

	/** 진단 프로젝트 ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 프로젝트명 */
	@Column(length = 100, nullable = false)
	private String name;

	/** 대상 URL */
	@Column(length = 500, nullable = false)
	private String targetBaseUrl;

	/** 진단 제외 경로 */
	@JdbcTypeCode(SqlTypes.JSON)
	private List<String> excludedPaths;

	/** 기본 실행 모드 */
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private RunMode defaultRunMode;

	/** 마지막 성공 실행 ID (crawl_runs.id) */
	private Long currentCrawlRunId;

	/** 생성 회원 ID (users.id) */
	@Column(nullable = false)
	private Long createdBy;

	/** 생성 일시 */
	@CreationTimestamp
	@Column(secondPrecision = 0, nullable = false, updatable = false)
	private LocalDateTime createdAt;

	/** 수정 일시 */
	@UpdateTimestamp
	@Column(secondPrecision = 0, nullable = false)
	private LocalDateTime updatedAt;

	/** null인 칸은 그대로 둠 */
	public void change(String name, String targetBaseUrl, List<String> excludedPaths, RunMode defaultRunMode) {
		this.name = name == null ? this.name : name;
		this.targetBaseUrl = targetBaseUrl == null ? this.targetBaseUrl : targetBaseUrl;
		this.excludedPaths = excludedPaths == null ? this.excludedPaths : excludedPaths;
		this.defaultRunMode = defaultRunMode == null ? this.defaultRunMode : defaultRunMode;
	}

	public void completeCrawl(Long crawlRunId) {
		currentCrawlRunId = crawlRunId;
	}
}
