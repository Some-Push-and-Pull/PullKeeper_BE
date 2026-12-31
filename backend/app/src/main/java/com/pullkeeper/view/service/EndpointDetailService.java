package com.pullkeeper.view.service;

import com.pullkeeper.view.dto.EndpointDetailResponse;
import com.pullkeeper.view.dto.EndpointListResponse;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.EndpointRoleAccess;
import com.pullkeeper.view.repository.EndpointParamRepository;
import com.pullkeeper.view.repository.EndpointRoleAccessRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** API 하나의 파라미터와 고른 역할로 보낸 요청, 받은 응답 (4.4.2 ~ 4.4.4) */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class EndpointDetailService {

	private final EndpointExchanges exchanges;
	private final EndpointParamRepository params;
	private final EndpointRoleAccessRepository accesses;

	/** 없는 API와 남의 API는 똑같이 404 */
	public EndpointDetailResponse get(Long endpointId, Long roleId, Long userId) {
		EndpointExchanges.Found found = exchanges.find(endpointId, roleId, userId);
		Endpoint endpoint = found.endpoint();
		return new EndpointDetailResponse(endpointId, endpoint.getMethod(), endpoint.getHost(), endpoint.getPathTemplate(),
				params.findByEndpointIdOrderById(endpointId).stream().map(EndpointDetailResponse.Param::of).toList(),
				EndpointListResponse.Access.of(roleId,
						accesses.findById(new EndpointRoleAccess.Key(endpointId, roleId)).orElse(null)),
				exchanges.sent(endpointId, roleId).stream().map(exchange -> exchanges.toCall(exchange, found)).toList());
	}
}
