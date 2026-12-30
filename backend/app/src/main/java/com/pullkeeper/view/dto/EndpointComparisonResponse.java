package com.pullkeeper.view.dto;

import java.util.List;

/** VIEW-009 응답. 비교할 것이 없으면 comparisons는 빈 배열이고 이유는 emptyReason */
public record EndpointComparisonResponse(String callerAlias, List<Comparison> comparisons, EmptyReason emptyReason) {

	/** NO_OTHER_ACCOUNT는 테스트 계정이 하나뿐, NO_RECORD는 다른 주인의 데이터를 부른 기록 없음 */
	public enum EmptyReason {
		NO_OTHER_ACCOUNT,
		NO_RECORD
	}

	/** 데이터의 주인마다 하나. exchange는 그 데이터로 부른 요청과 받은 응답 */
	public record Comparison(Long ownerAccountId, String ownerAlias, boolean isMine, boolean isEstimated,
			EndpointDetailResponse.Call exchange) {
	}

	public static EndpointComparisonResponse empty(EmptyReason reason) {
		return new EndpointComparisonResponse(null, List.of(), reason);
	}
}
