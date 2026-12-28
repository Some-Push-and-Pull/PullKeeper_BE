package com.pullkeeper.view.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.UpdateTimestamp;

/** 화면 이름 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "screen_labels")
public class ScreenLabel {

	/** 화면 이름 ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 프로젝트 ID (projects.id) */
	@Column(nullable = false)
	private Long projectId;

	/** 경로 틀 */
	@Column(length = 500, nullable = false)
	private String routeTemplate;

	/** 화면 이름 */
	@Column(length = 40, nullable = false)
	private String name;

	/** 수정 회원 ID (users.id) */
	@Column(nullable = false)
	private Long updatedBy;

	/** 수정 일시 */
	@UpdateTimestamp
	@Column(secondPrecision = 0, nullable = false)
	private LocalDateTime updatedAt;

	public void rename(String name, Long userId) {
		this.name = name;
		updatedBy = userId;
	}
}
