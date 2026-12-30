package com.pullkeeper.view.service;

import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.service.CrawlRunAccess;
import com.pullkeeper.project.ProjectErrorCode;
import com.pullkeeper.project.repository.TargetRoleRepository;
import com.pullkeeper.view.ViewErrorCode;
import com.pullkeeper.view.dto.EndpointDetailResponse.Call;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.Exchange;
import com.pullkeeper.view.repository.EndpointRepository;
import com.pullkeeper.view.repository.ExchangeRepository;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 내 프로젝트의 API인지 확인하고, 고른 역할로 보낸 요청 조회. VIEW-008과 VIEW-009가 함께 쓰고, 순서는 VIEW-012도 사용 */
@Component
@RequiredArgsConstructor
class EndpointExchanges {

	/** 요청 종류는 enum에 적힌 순서(화면, 탐침, 다시 부르기). 같은 종류면 200, 300번대, 먼저 기록한 것 순서 */
	static final Comparator<Exchange> ORDER = Comparator.comparing(Exchange::getKind)
			.thenComparing(exchange -> !isSuccess(exchange))
			.thenComparing(Exchange::getRecordedAt).thenComparing(Exchange::getId);

	private final CrawlRunAccess runAccess;
	private final EndpointRepository endpoints;
	private final TargetRoleRepository roles;
	private final ExchangeRepository exchanges;
	private final ExchangeBodies bodies;

	/** roles는 실행 당시의 설정. 별칭을 나중에 바꿨어도 실행 당시의 별칭을 사용 */
	record Found(Endpoint endpoint, CrawlRun run, RunRoles roles) {
	}

	/** 없는 API와 남의 API는 똑같이 404 */
	Found find(Long endpointId, Long roleId, Long userId) {
		Endpoint endpoint = endpoints.findById(endpointId).orElseThrow(() -> notFound(endpointId));
		CrawlRun run = runAccess.findOwned(endpoint.getCrawlRunId(), userId).orElseThrow(() -> notFound(endpointId));
		// 숨긴 역할도 지난 실행에서는 볼 수 있어 숨김 여부는 확인하지 않음
		if (!roles.existsByIdAndProjectId(roleId, run.getProjectId())) {
			throw new BusinessException(ProjectErrorCode.ROLE_NOT_FOUND, "roleId=" + roleId);
		}
		return new Found(endpoint, run, new RunRoles(run.getConfigSnapshotJson()));
	}

	/** 화면은 첫 번째를 먼저 표시 */
	List<Exchange> sent(Long endpointId, Long roleId) {
		return exchanges.findByEndpointIdAndTargetRoleId(endpointId, roleId).stream().sorted(ORDER).toList();
	}

	Call toCall(Exchange exchange, Found found) {
		String dir = found.run().getResultDir();
		return Call.of(exchange, found.roles().alias(exchange.getTargetAccountId()),
				bodies.read(dir, exchange.getReqBodyFileKey(), exchange.getId()),
				bodies.read(dir, exchange.getResBodyFileKey(), exchange.getId()));
	}

	private static boolean isSuccess(Exchange exchange) {
		Integer status = exchange.getStatusCode();
		return status != null && status >= 200 && status < 400;
	}

	private static BusinessException notFound(Long endpointId) {
		return new BusinessException(ViewErrorCode.ENDPOINT_NOT_FOUND, "endpointId=" + endpointId);
	}
}
