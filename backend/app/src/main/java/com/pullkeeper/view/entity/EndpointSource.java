package com.pullkeeper.view.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** API 수집 출처 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@IdClass(EndpointSource.Key.class)
@Table(name = "endpoint_sources")
public class EndpointSource {

	/** API ID (endpoints.id) */
	@Id
	private Long endpointId;

	/** 출처 */
	@Id
	@Enumerated(EnumType.STRING)
	private CollectSource source;

	public record Key(Long endpointId, CollectSource source) implements Serializable {
	}
}
