package com.pullkeeper.crawl.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.entity.CrawlRunStatus;
import com.pullkeeper.crawl.repository.CrawlRunRepository;
import com.pullkeeper.view.service.ResultSaveException;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** 엔진과 저장을 가짜로 바꿔 실행이 끝난 뒤 남기는 이유만 확인 */
@ExtendWith(MockitoExtension.class)
class CrawlWorkerTest {

	@Mock CrawlRunRepository runs;
	@Mock CrawlEngine engine;
	@Mock CrawlRunRecorder recorder;
	@InjectMocks CrawlWorker worker;

	@BeforeEach
	void queueOneRun() {
		CrawlRun run = CrawlRun.builder().id(7L).build();
		when(runs.findFirstByStatusOrderById(CrawlRunStatus.QUEUED)).thenReturn(Optional.of(run));
		when(recorder.start(7L)).thenReturn(Optional.of(run));
	}

	@Test
	@DisplayName("엔진이 끝나면 결과를 저장하고 실패로 바꾸지 않는다")
	void savesResult() {
		worker.runNext();
		verify(recorder).finish(7L);
		verify(recorder, never()).fail(anyLong(), anyString());
	}

	@Test
	@DisplayName("결과 파일이 잘못되어 저장하지 못하면 어떤 파일인지 이유로 남긴다")
	void leavesReasonOfSaveFailure() {
		ResultSaveException failure = mock(ResultSaveException.class);
		when(failure.getMessage()).thenReturn("엔진 결과 파일을 읽을 수 없음: 04-replay.json");
		doThrow(failure).when(recorder).finish(7L);
		worker.runNext();
		verify(recorder).fail(7L, "엔진 결과를 저장하지 못했습니다. 엔진 결과 파일을 읽을 수 없음: 04-replay.json");
	}

	@Test
	@DisplayName("DB 오류로 저장하지 못하면 자세한 내용은 로그에만 두고 저장 실패로 남긴다")
	void hidesDatabaseError() {
		doThrow(new RuntimeException("jdbc:mysql://secret")).when(recorder).finish(7L);
		worker.runNext();
		verify(recorder).fail(7L, "엔진 결과를 DB에 저장하지 못했습니다. 서버 로그를 확인하세요.");
	}

	@Test
	@DisplayName("엔진이 실패하면 저장하지 않고 엔진의 이유를 남긴다")
	void doesNotSaveWhenEngineFails() throws Exception {
		doThrow(new CrawlFailedException("엔진이 결과를 남기지 않았습니다.")).when(engine).run(any(), any());
		worker.runNext();
		verify(recorder, never()).finish(anyLong());
		verify(recorder).fail(7L, "엔진이 결과를 남기지 않았습니다.");
	}
}
