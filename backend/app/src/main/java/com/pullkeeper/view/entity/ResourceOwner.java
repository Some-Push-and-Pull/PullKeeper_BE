package com.pullkeeper.view.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 데이터 주인 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "resource_owners")
public class ResourceOwner {

	/** 데이터 주인 ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 실행 ID (crawl_runs.id) */
	@Column(nullable = false)
	private Long crawlRunId;

	/** 데이터 종류 */
	@Column(length = 100, nullable = false)
	private String resourceType;

	/** 데이터 번호 */
	@Column(length = 200, nullable = false)
	private String resourceKey;

	/** 테스트 계정 ID (target_accounts.id) */
	@Column(nullable = false)
	private Long targetAccountId;

	/** 확정 여부 */
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private Certainty certainty;
}
