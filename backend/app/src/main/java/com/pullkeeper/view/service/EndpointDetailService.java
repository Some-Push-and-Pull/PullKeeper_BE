package com.pullkeeper.view.service;

import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.service.CrawlRunAccess;
import com.pullkeeper.project.ProjectErrorCode;
import com.pullkeeper.project.repository.TargetRoleRepository;
import com.pullkeeper.view.ViewErrorCode;
import com.pullkeeper.view.dto.EndpointDetailResponse;
import com.pullkeeper.view.dto.EndpointListResponse;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.EndpointRoleAccess;
import com.pullkeeper.view.entity.Exchange;
import com.pullkeeper.view.repository.EndpointParamRepository;
import com.pullkeeper.view.repository.EndpointRepository;
import com.pullkeeper.view.repository.EndpointRoleAccessRepository;
import com.pullkeeper.view.repository.ExchangeRepository;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** API 하나의 파라미터와 고른 역할로 보낸 요청, 받은 응답 (4.4.2 ~ 4.4.4) */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class EndpointDetailService {

	/** 요청 종류는 enum에 적힌 순서(화면, 탐침, 다시 부르기). 같은 종류면 200, 300번대, 먼저 기록한 것 순서 */
	private static final Comparator<Exchange> ORDER = Comparator.comparing(Exchange::getKind)
			.thenComparing(exchange -> !isSuccess(exchange))
			.thenComparing(Exchange::getRecordedAt).thenComparing(Exchange::getId);

	private final CrawlRunAccess runAccess;
	private final EndpointRepository endpoints;
	private final TargetRoleRepository roles;
	private final EndpointParamRepository params;
	private final EndpointRoleAccessRepository accesses;
	private final ExchangeRepository exchanges;
	private final ExchangeBodies bodies;

	/** 없는 API와 남의 API는 똑같이 404 */
	public EndpointDetailResponse get(Long endpointId, Long roleId, Long userId) {
		Endpoint endpoint = endpoints.findById(endpointId).orElseThrow(() -> notFound(endpointId));
		CrawlRun run = runAccess.findOwned(endpoint.getCrawlRunId(), userId).orElseThrow(() -> notFound(endpointId));
		// 숨긴 역할도 지난 실행에서는 볼 수 있어 숨김 여부는 확인하지 않음
		if (!roles.existsByIdAndProjectId(roleId, run.getProjectId())) {
			throw new BusinessException(ProjectErrorCode.ROLE_NOT_FOUND, "roleId=" + roleId);
		}
		// 별칭을 나중에 바꿨어도 실행 당시의 별칭을 사용
		RunRoles runRoles = new RunRoles(run.getConfigSnapshotJson());
		return new EndpointDetailResponse(endpointId, endpoint.getMethod(), endpoint.getHost(), endpoint.getPathTemplate(),
				params.findByEndpointIdOrderById(endpointId).stream().map(EndpointDetailResponse.Param::of).toList(),
				EndpointListResponse.Access.of(roleId,
						accesses.findById(new EndpointRoleAccess.Key(endpointId, roleId)).orElse(null)),
				exchanges(endpointId, roleId, run, runRoles));
	}

	private List<EndpointDetailResponse.Call> exchanges(Long endpointId, Long roleId, CrawlRun run, RunRoles runRoles) {
		return exchanges.findByEndpointIdAndTargetRoleId(endpointId, roleId).stream().sorted(ORDER)
				.map(exchange -> EndpointDetailResponse.Call.of(exchange, runRoles.alias(exchange.getTargetAccountId()),
						bodies.read(run.getResultDir(), exchange.getReqBodyFileKey(), exchange.getId()),
						bodies.read(run.getResultDir(), exchange.getResBodyFileKey(), exchange.getId())))
				.toList();
	}

	private static boolean isSuccess(Exchange exchange) {
		Integer status = exchange.getStatusCode();
		return status != null && status >= 200 && status < 400;
	}

	private static BusinessException notFound(Long endpointId) {
		return new BusinessException(ViewErrorCode.ENDPOINT_NOT_FOUND, "endpointId=" + endpointId);
	}
}
