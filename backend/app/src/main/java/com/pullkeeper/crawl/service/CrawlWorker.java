package com.pullkeeper.crawl.service;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.entity.CrawlRunStatus;
import com.pullkeeper.crawl.repository.CrawlRunRepository;
import com.pullkeeper.view.service.CrawlResultSaver;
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
	private final CrawlResultSaver resultSaver;

	/** 지난번에 서버가 꺼지면서 끝맺지 못한 실행을 정리한다 */
	@PostConstruct
	void failInterruptedRuns() {
		for (CrawlRun run : runs.findByStatus(CrawlRunStatus.RUNNING)) {
			engine.cleanUp(Path.of(run.getResultDir()));
			run.fail("서버가 다시 시작되어 중단됨");
			runs.save(run);
		}
	}

	@Scheduled(fixedDelay = 1000)
	void runNext() {
		runs.findFirstByStatusOrderById(CrawlRunStatus.QUEUED).ifPresent(this::execute);
	}

	private void execute(CrawlRun queued) {
		queued.start();
		CrawlRun run = runs.save(queued);
		try {
			engine.run(run, progress -> {
				run.updateProgress(progress);
				runs.save(run);
			});
			resultSaver.save(run);
			run.done();
		} catch (CrawlFailedException e) {
			run.fail(e.getMessage());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			run.fail("서버가 꺼져 중단됨");
		} catch (Exception e) {
			log.error("구조 파악 실행 실패 runId={}", run.getId(), e);
			run.fail("구조 파악을 끝내지 못했습니다. 서버 로그를 확인하세요.");
		}
		runs.save(run);
	}
}
