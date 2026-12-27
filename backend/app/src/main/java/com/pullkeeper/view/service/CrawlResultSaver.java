package com.pullkeeper.view.service;

import com.pullkeeper.crawl.entity.CrawlRun;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 엔진의 결과 파일을 테이블로 옮긴다 (2.4.3의 저장 부분, C.6의 표). 아직 비어 있다 */
@Service
public class CrawlResultSaver {

	/**
	 * 엔진이 정상으로 끝나면 불린다. 결과 파일은 run.getResultDir()에 있다.
	 * 여기서 예외가 나면 모두 되돌리고 실행이 FAILED가 된다. 상태는 부른 쪽에서 DONE으로 바꾼다.
	 * 저장이 끝나면 프로젝트의 currentCrawlRunId를 이 실행으로 바꿔야 API 시각화 탭이 열린다.
	 */
	@Transactional
	public void save(CrawlRun run) {
		// 2.4.3 저장 담당이 채운다
	}
}
