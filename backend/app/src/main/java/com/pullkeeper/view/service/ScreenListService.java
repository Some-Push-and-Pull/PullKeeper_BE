package com.pullkeeper.view.service;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.service.CrawlRunAccess;
import com.pullkeeper.view.dto.ScreenListResponse;
import com.pullkeeper.view.entity.Screen;
import com.pullkeeper.view.entity.ScreenLabel;
import com.pullkeeper.view.repository.ScreenLabelRepository;
import com.pullkeeper.view.repository.ScreenRepository;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 화면 지도에 그릴 화면 목록 (4.1.1, 4.1.2) */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class ScreenListService {

	/** MySQL의 글자 순서는 ~를 글자보다 앞에 놓아, 고정 조각이 먼저 오도록 서버에서 정렬 */
	private static final Comparator<Screen> ORDER =
			Comparator.comparingInt(Screen::getSegmentCount).thenComparing(Screen::getSortKey);

	private final CrawlRunAccess runAccess;
	private final ScreenRepository screens;
	private final ScreenLabelRepository labels;
	private final ScreenSummaries summaries;

	public ScreenListResponse list(Long runId, Long userId) {
		CrawlRun run = runAccess.requireDone(runId, userId);
		List<Screen> found = screens.findByCrawlRunId(runId).stream().sorted(ORDER).toList();
		Map<String, String> names = labels.findByProjectId(run.getProjectId()).stream()
				.collect(Collectors.toMap(ScreenLabel::getRouteTemplate, ScreenLabel::getName));
		Map<Long, ScreenSummaries.Summary> byScreen = summaries.load(found.stream().map(Screen::getId).toList());
		return new ScreenListResponse(found.stream().map(screen -> {
			ScreenSummaries.Summary summary = byScreen.get(screen.getId());
			return ScreenListResponse.Item.of(screen, names.get(screen.getRouteTemplate()), summary.endpointIds().size(),
					summary.roles().stream().map(ScreenSummaries.RoleView::view).toList());
		}).toList());
	}
}
