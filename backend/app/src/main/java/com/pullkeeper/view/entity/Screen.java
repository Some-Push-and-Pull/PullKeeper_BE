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

/** 화면 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "screens")
public class Screen {

	/** 화면 ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 실행 ID (crawl_runs.id) */
	@Column(nullable = false)
	private Long crawlRunId;

	/** 경로 틀 */
	@Column(length = 500, nullable = false)
	private String routeTemplate;

	/** 세그먼트 수 */
	@Column(nullable = false)
	private int segmentCount;

	/** 정렬 키 */
	@Column(length = 600, nullable = false)
	private String sortKey;
}
