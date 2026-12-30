package com.pullkeeper.view.dto;

import com.pullkeeper.view.entity.AccessResult;
import com.pullkeeper.view.entity.CollectSource;
import com.pullkeeper.view.entity.EndpointRoleAccess;
import com.pullkeeper.view.entity.Suspicion;
import com.pullkeeper.view.entity.UnknownReason;
import java.util.List;

/** VIEW-007 응답. 고정 경로가 변수보다, 상위 경로가 하위 경로보다 먼저 나오는 순서 */
public record EndpointListResponse(List<Item> endpoints) {

	/** paramNames는 로그인에 쓰는 헤더와 쿠키를 뺀 이름. screenIds는 역할과 상관없이 이 API를 부른 화면 */
	public record Item(Long endpointId, String method, String host, String pathTemplate, String folderPath, String sortKey,
			boolean isCommon, RecordState recordState, List<CollectSource> sources, List<String> paramNames,
			List<Long> screenIds, List<Access> access) {
	}

	/** 역할 하나의 저장된 판정. 직급이 높은 순서, 비로그인은 맨 뒤 */
	public record Access(Long roleId, AccessResult result, UnknownReason unknownReason, Suspicion suspicion) {

		/** 저장된 판정을 그대로 전달. 판정이 없는 칸은 허용으로 보이지 않게 미확인으로 표시 (3.7.3). VIEW-008도 함께 사용 */
		public static Access of(Long roleId, EndpointRoleAccess access) {
			if (access == null) {
				return new Access(roleId, AccessResult.UNKNOWN, UnknownReason.NOT_SENT, Suspicion.NONE);
			}
			return new Access(roleId, access.getResult(), access.getUnknownReason(), access.getSuspicion());
		}
	}

	/** 순서대로 요청과 응답 있음, 요청만 있음, 주소만 찾음 */
	public enum RecordState {
		FULL,
		REQUEST_ONLY,
		ADDRESS_ONLY
	}
}
