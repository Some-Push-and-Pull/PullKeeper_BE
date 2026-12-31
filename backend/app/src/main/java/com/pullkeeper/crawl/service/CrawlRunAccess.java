package com.pullkeeper.crawl.service;

import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.crawl.CrawlErrorCode;
import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.entity.CrawlRunStatus;
import com.pullkeeper.crawl.repository.CrawlRunRepository;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 내가 만든 프로젝트의 실행인지 확인 (C.4 회원 확인). 실행 결과를 보여 주는 다른 모듈용 */
@Component
@RequiredArgsConstructor
public class CrawlRunAccess {

	private final CrawlRunRepository runs;

	/** 없는 실행과 남의 실행은 똑같이 빈 값 */
	public Optional<CrawlRun> findOwned(Long runId, Long userId) {
		return runs.findOwned(runId, userId);
	}

	/** 결과 저장까지 끝난 실행만 허용. 없거나 남의 실행이면 404, 끝나지 않았으면 409 */
	public CrawlRun requireDone(Long runId, Long userId) {
		CrawlRun run = findOwned(runId, userId)
				.orElseThrow(() -> new BusinessException(CrawlErrorCode.RUN_NOT_FOUND, "runId=" + runId));
		if (run.getStatus() != CrawlRunStatus.DONE) {
			throw new BusinessException(CrawlErrorCode.RUN_NOT_DONE, "runId=" + runId);
		}
		return run;
	}

	/** 같은 프로젝트에서 바로 앞에 성공한 실행. 실패하거나 취소한 실행은 건너뜀. 회원 확인을 마친 실행만 넘길 것 */
	public Optional<CrawlRun> findPreviousDone(CrawlRun run) {
		return runs.findFirstByProjectIdAndStatusAndIdLessThanOrderByIdDesc(run.getProjectId(), CrawlRunStatus.DONE,
				run.getId());
	}
}
