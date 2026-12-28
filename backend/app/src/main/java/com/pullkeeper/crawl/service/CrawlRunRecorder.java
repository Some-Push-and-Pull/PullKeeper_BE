package com.pullkeeper.crawl.service;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.entity.CrawlRunStatus;
import com.pullkeeper.crawl.repository.CrawlRunRepository;
import com.pullkeeper.project.service.ProjectService;
import com.pullkeeper.view.service.CrawlResultSaver;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 실행 상태를 바꾼다. 바꾸기 전에 지금 상태를 DB에서 다시 확인한다.
 * 그래서 실행 취소(CRAWL-004)가 생겨도 취소한 실행이 "진행 중"이나 "완료"로 덮이지 않는다.
 */
@Component
@Transactional
@RequiredArgsConstructor
class CrawlRunRecorder {

	private final CrawlRunRepository runs;
	private final CrawlResultSaver resultSaver;
	private final ProjectService projects;

	/** 대기 중일 때만 시작한다. 그사이 취소됐으면 비어 있다 */
	Optional<CrawlRun> start(Long runId) {
		return change(runId, CrawlRunStatus.QUEUED, CrawlRun::start);
	}

	void updateProgress(Long runId, Map<String, Object> progress) {
		change(runId, CrawlRunStatus.RUNNING, run -> run.updateProgress(progress));
	}

	/** 결과 저장, 완료 표시, 마지막 성공 실행 바꾸기를 함께 끝낸다. 하나라도 실패하면 모두 되돌린다 (2.4.3) */
	void finish(Long runId) {
		change(runId, CrawlRunStatus.RUNNING, run -> {
			resultSaver.save(run);
			run.done();
			projects.changeCurrentRun(run.getProjectId(), runId);
		});
	}

	void fail(Long runId, String reason) {
		change(runId, CrawlRunStatus.RUNNING, run -> run.fail(reason));
	}

	private Optional<CrawlRun> change(Long runId, CrawlRunStatus expected, Consumer<CrawlRun> change) {
		Optional<CrawlRun> run = runs.findForUpdate(runId).filter(r -> r.getStatus() == expected);
		run.ifPresent(change);
		return run;
	}
}
