package com.pullkeeper.crawl.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.crawl.CrawlErrorCode;
import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.entity.CrawlRunStatus;
import com.pullkeeper.crawl.repository.CrawlRunRepository;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class CrawlRunAccessTest {

	private final CrawlRunRepository runs = mock(CrawlRunRepository.class);
	private final CrawlRunAccess access = new CrawlRunAccess(runs);

	private CrawlRun exists(CrawlRunStatus status) {
		CrawlRun run = CrawlRun.builder().id(11L).status(status).build();
		when(runs.findOwned(11L, 7L)).thenReturn(Optional.of(run));
		return run;
	}

	@Test
	@DisplayName("내 실행이고 끝났으면 돌려준다")
	void returnsDoneRun() {
		CrawlRun run = exists(CrawlRunStatus.DONE);
		assertThat(access.requireDone(11L, 7L)).isSameAs(run);
	}

	@ParameterizedTest
	@EnumSource(value = CrawlRunStatus.class, names = "DONE", mode = EnumSource.Mode.EXCLUDE)
	@DisplayName("결과 저장이 끝나지 않은 실행은 RUN_NOT_DONE")
	void rejectsUnfinishedRun(CrawlRunStatus status) {
		exists(status);
		assertThatThrownBy(() -> access.requireDone(11L, 7L)).isInstanceOfSatisfying(BusinessException.class,
				e -> assertThat(e.getErrorCode()).isEqualTo(CrawlErrorCode.RUN_NOT_DONE));
	}

	@Test
	@DisplayName("없거나 남의 실행이면 RUN_NOT_FOUND")
	void rejectsOthersRun() {
		exists(CrawlRunStatus.DONE);
		assertThatThrownBy(() -> access.requireDone(11L, 8L)).isInstanceOfSatisfying(BusinessException.class,
				e -> assertThat(e.getErrorCode()).isEqualTo(CrawlErrorCode.RUN_NOT_FOUND));
	}

	@Test
	@DisplayName("앞 실행은 같은 프로젝트에서 성공한 실행 중에 찾는다")
	void findsPreviousDone() {
		CrawlRun before = CrawlRun.builder().id(9L).build();
		when(runs.findFirstByProjectIdAndStatusAndIdLessThanOrderByIdDesc(3L, CrawlRunStatus.DONE, 11L))
				.thenReturn(Optional.of(before));
		assertThat(access.findPreviousDone(CrawlRun.builder().id(11L).projectId(3L).build())).containsSame(before);
	}
}
