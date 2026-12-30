package com.pullkeeper.view.service;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.service.CrawlRunAccess;
import com.pullkeeper.project.entity.Project;
import com.pullkeeper.project.repository.ProjectRepository;
import com.pullkeeper.view.dto.ExportFile;
import com.pullkeeper.view.entity.Exchange;
import com.pullkeeper.view.repository.EndpointListRepository;
import com.pullkeeper.view.repository.EndpointListRepository.ScreenRow;
import com.pullkeeper.view.repository.ScreenRepository;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** 실행에서 찾은 모든 API를 Postman 파일로 저장 (4.5.3) */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class PostmanExportService {

	private final CrawlRunAccess runAccess;
	private final ProjectRepository projects;
	private final EndpointListRepository repository;
	private final ScreenRepository screens;
	private final ExchangeBodies bodies;
	private final JsonMapper json;

	public ExportFile export(Long runId, Long userId) {
		CrawlRun run = runAccess.requireDone(runId, userId);
		Project project = projects.findById(run.getProjectId()).orElseThrow();
		List<Exchange> exchanges = repository.findExchanges(runId);
		// 다른 API에서 본 토큰이 응답에 섞여 있을 수 있어, 파일을 만들기 전에 실행의 요청을 모두 읽음
		ExportMask mask = new ExportMask();
		exchanges.forEach(exchange -> mask.learn(exchange, requestBody(run, exchange), responseBody(run, exchange)));
		Map<Long, List<Long>> screenIds = repository.findScreens(runId).stream()
				.collect(groupingBy(ScreenRow::endpointId, mapping(ScreenRow::screenId, toList())));
		PostmanCollection collection = new PostmanCollection(mask, new RunRoles(run.getConfigSnapshotJson()),
				String.valueOf(run.getConfigSnapshotJson().get("targetBaseUrl")),
				exchange -> requestBody(run, exchange), exchange -> responseBody(run, exchange));
		Map<String, Object> content = collection.build(project.getName(),
				repository.findEndpoints(runId).stream().sorted(EndpointListService.ORDER).toList(),
				screens.findByCrawlRunId(runId).stream().sorted(ScreenListService.ORDER).toList(), screenIds,
				exchanges.stream().sorted(EndpointDetailService.ORDER).collect(groupingBy(Exchange::getEndpointId)));
		return new ExportFile(ExportFile.name(project.getName(), "Postman", run.getStartedAt(), "json"),
				json.writeValueAsBytes(content));
	}

	private String requestBody(CrawlRun run, Exchange exchange) {
		return bodies.read(run.getResultDir(), exchange.getReqBodyFileKey(), exchange.getId());
	}

	private String responseBody(CrawlRun run, Exchange exchange) {
		return bodies.read(run.getResultDir(), exchange.getResBodyFileKey(), exchange.getId());
	}
}
