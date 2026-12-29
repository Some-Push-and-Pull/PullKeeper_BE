package com.pullkeeper.view.service;

import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.service.CrawlRunAccess;
import com.pullkeeper.view.ViewErrorCode;
import com.pullkeeper.view.dto.ScreenDetailResponse;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.Screen;
import com.pullkeeper.view.entity.ScreenEndpoint;
import com.pullkeeper.view.entity.ScreenLabel;
import com.pullkeeper.view.entity.UiElement;
import com.pullkeeper.view.repository.EndpointRepository;
import com.pullkeeper.view.repository.ScreenLabelRepository;
import com.pullkeeper.view.repository.ScreenRepository;
import com.pullkeeper.view.repository.UiElementRepository;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 화면 하나의 상세와 부르는 API (4.3.1) */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class ScreenDetailService {

	private final CrawlRunAccess runAccess;
	private final ScreenRepository screens;
	private final ScreenLabelRepository labels;
	private final EndpointRepository endpoints;
	private final UiElementRepository uiElements;
	private final ScreenSummaries summaries;

	/** 버튼 글자와 종류의 짝 */
	private record Element(String text, String kind) {
	}

	/** 없는 화면과 남의 화면은 똑같이 404 */
	public ScreenDetailResponse get(Long screenId, Long userId) {
		Screen screen = screens.findById(screenId).orElseThrow(() -> notFound(screenId));
		CrawlRun run = runAccess.findOwned(screen.getCrawlRunId(), userId).orElseThrow(() -> notFound(screenId));
		String name = labels.findByProjectIdAndRouteTemplate(run.getProjectId(), screen.getRouteTemplate())
				.map(ScreenLabel::getName).orElse(null);
		ScreenSummaries.Summary summary = summaries.load(List.of(screenId)).get(screenId);
		return new ScreenDetailResponse(screenId, screen.getRouteTemplate(), name,
				summary.roles().stream().map(role -> ScreenDetailResponse.View.of(role.view(), role.row())).toList(),
				calls(summary));
	}

	private List<ScreenDetailResponse.Call> calls(ScreenSummaries.Summary summary) {
		Map<Long, List<ScreenEndpoint>> links = summary.links().stream()
				.collect(Collectors.groupingBy(ScreenEndpoint::getEndpointId));
		Map<Long, UiElement> elements = uiElements.findAllById(summary.links().stream().map(ScreenEndpoint::getUiElementId)
				.filter(Objects::nonNull).distinct().toList()).stream()
				.collect(Collectors.toMap(UiElement::getId, Function.identity()));
		return endpoints.findAllById(summary.endpointIds()).stream()
				.sorted(Comparator.comparing(Endpoint::getSortKey).thenComparing(Endpoint::getId))
				.map(endpoint -> toCall(endpoint, links.get(endpoint.getId()), elements)).toList();
	}

	private static ScreenDetailResponse.Call toCall(Endpoint endpoint, List<ScreenEndpoint> links,
			Map<Long, UiElement> elements) {
		List<Element> called = links.stream().map(ScreenEndpoint::getUiElementId).filter(Objects::nonNull).map(elements::get)
				.filter(element -> element != null && element.getText() != null)
				.map(element -> new Element(element.getText(), element.getKind())).distinct().toList();
		return new ScreenDetailResponse.Call(endpoint.getId(), endpoint.isCommon(),
				links.stream().map(ScreenEndpoint::getTriggerKind).distinct().sorted().toList(),
				called.stream().map(Element::text).toList(), called.stream().map(Element::kind).toList());
	}

	private static BusinessException notFound(Long screenId) {
		return new BusinessException(ViewErrorCode.SCREEN_NOT_FOUND, "screenId=" + screenId);
	}
}
