package com.pullkeeper.view.dto;

import com.pullkeeper.view.entity.CollectSource;
import java.util.List;

/** VIEW-001 응답. 역할은 직급이 높은 순서, 비로그인은 맨 뒤 */
public record RunSummaryResponse(Long defaultRoleId, int screenTotal, int endpointTotal, List<CollectSource> sources,
		List<Role> roles) {

	/** 로그인에 실패한 역할은 loginFailed가 true이고 allowedEndpoints가 null */
	public record Role(Long roleId, String displayName, int enteredScreens, Integer allowedEndpoints,
			boolean loginFailed) {
	}
}
