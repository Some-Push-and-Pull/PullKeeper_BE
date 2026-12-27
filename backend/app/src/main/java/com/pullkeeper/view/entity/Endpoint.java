package com.pullkeeper.view.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** API */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "endpoints")
public class Endpoint {

	/** API ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 실행 ID (crawl_runs.id) */
	@Column(nullable = false)
	private Long crawlRunId;

	/** 메서드 */
	@Column(length = 10, nullable = false)
	private String method;

	/** 호스트 */
	@Column(length = 255, nullable = false)
	private String host;

	/** 경로 틀 */
	@Column(length = 500, nullable = false)
	private String pathTemplate;

	/** 폴더 경로 */
	@Column(length = 500, nullable = false)
	private String folderPath;

	/** 정렬 키 */
	@Column(length = 600, nullable = false)
	private String sortKey;

	/** 존재 확인 여부 */
	@Column(name = "is_verified", nullable = false)
	private boolean verified;

	/** 공통 요청 여부 */
	@Column(name = "is_common", nullable = false)
	private boolean common;
}
