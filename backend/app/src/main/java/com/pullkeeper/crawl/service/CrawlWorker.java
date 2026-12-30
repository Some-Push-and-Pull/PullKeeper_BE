package com.pullkeeper.crawl.service;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.entity.CrawlRunStatus;
import com.pullkeeper.crawl.repository.CrawlRunRepository;
import com.pullkeeper.view.service.ResultSaveException;
import jakarta.annotation.PostConstruct;
import java.nio.file.Path;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 대기열 (2.4.2). 실행을 시작시키는 곳은 여기 하나다. 앞의 실행이 끝나야 다음 차례가 오므로 한 번에 하나만 돈다.
 * ponytail: 서버가 한 대일 때만 맞다. 여러 대로 늘리면 상태를 확인하면서 바꾸는 잠금이 필요하다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CrawlWorker {

	private final CrawlRunRepository runs;
	private final CrawlEngine engine;
	private final CrawlRunRecorder recorder;

	/** 지난번에 서버가 꺼지면서 끝맺지 못한 실행을 정리한다 */
	@PostConstruct
	void failInterruptedRuns() {
		for (CrawlRun run : runs.findByStatus(CrawlRunStatus.RUNNING)) {
			engine.cleanUp(Path.of(run.getResultDir()));
			recorder.fail(run.getId(), "서버가 다시 시작되어 중단됨");
		}
	}

	@Scheduled(fixedDelay = 1000)
	void runNext() {
		runs.findFirstByStatusOrderById(CrawlRunStatus.QUEUED).flatMap(queued -> recorder.start(queued.getId())).ifPresent(this::execute);
	}

	private void execute(CrawlRun run) {
		Long runId = run.getId();
		try {
			engine.run(run, progress -> recorder.updateProgress(runId, progress));
			finish(runId);
		} catch (CrawlFailedException e) {
			recorder.fail(runId, e.getMessage());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			recorder.fail(runId, "서버가 꺼져 중단됨");
		} catch (Exception e) {
			log.error("구조 파악 실행 실패 runId={}", runId, e);
			recorder.fail(runId, "구조 파악을 끝내지 못했습니다. 서버 로그를 확인하세요.");
		}
	}

	/** 엔진은 끝났는데 저장하다 실패하면 엔진의 실패와 구분되는 이유를 남긴다 (2.4.3) */
	private void finish(Long runId) {
		try {
			recorder.finish(runId);
		} catch (ResultSaveException e) {
			log.error("엔진 결과 저장 실패 runId={}", runId, e);
			throw new CrawlFailedException("엔진 결과를 저장하지 못했습니다. " + e.getMessage());
		} catch (RuntimeException e) {
			log.error("엔진 결과 저장 실패 runId={}", runId, e);
			throw new CrawlFailedException("엔진 결과를 DB에 저장하지 못했습니다. 서버 로그를 확인하세요.");
		}
	}
}
