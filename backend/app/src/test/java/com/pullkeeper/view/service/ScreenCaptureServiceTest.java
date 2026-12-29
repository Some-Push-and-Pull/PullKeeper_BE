package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.common.exception.CommonErrorCode;
import com.pullkeeper.common.exception.ErrorCode;
import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.service.CrawlRunAccess;
import com.pullkeeper.view.ViewErrorCode;
import com.pullkeeper.view.entity.Screen;
import com.pullkeeper.view.entity.ScreenRoleView;
import com.pullkeeper.view.repository.ScreenRepository;
import com.pullkeeper.view.repository.ScreenRoleViewRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 스프링과 DB 없이 임시 폴더로 사진 파일 고르기만 확인 (4.1.4) */
class ScreenCaptureServiceTest {

	private static final Long SCREEN = 101L;
	private static final Long ADMIN = 5L;
	private static final Long STAFF = 6L;
	private static final Long ME = 7L;

	@TempDir
	Path root;

	private final CrawlRunAccess runAccess = mock(CrawlRunAccess.class);
	private final ScreenRepository screens = mock(ScreenRepository.class);
	private final ScreenRoleViewRepository screenRoleViews = mock(ScreenRoleViewRepository.class);
	private final ScreenCaptureService service = new ScreenCaptureService(runAccess, screens, screenRoleViews);

	private Path dir;

	@BeforeEach
	void setUp() throws IOException {
		dir = Files.createDirectories(root.resolve("run-11"));
		when(screens.findById(SCREEN)).thenReturn(Optional.of(Screen.builder().id(SCREEN).crawlRunId(11L).build()));
		when(runAccess.findOwned(11L, ME)).thenReturn(Optional.of(CrawlRun.builder().resultDir(dir.toString()).build()));
	}

	private void captured(Long roleId, String key) {
		when(screenRoleViews.findByScreenIdAndTargetRoleId(SCREEN, roleId))
				.thenReturn(Optional.of(ScreenRoleView.builder().captureFileKey(key).build()));
	}

	private Path file(String key) throws IOException {
		Path file = dir.resolve(key);
		Files.createDirectories(file.getParent());
		return Files.write(file, new byte[] { 1 });
	}

	private void assertRejected(Long roleId, String size, Long userId, ErrorCode expected) {
		assertThatThrownBy(() -> service.find(SCREEN, roleId, size, userId)).isInstanceOfSatisfying(BusinessException.class,
				e -> assertThat(e.getErrorCode()).isEqualTo(expected));
	}

	@Test
	@DisplayName("thumb은 _thumb.jpg를, full은 원래 사진을 고른다")
	void picksBySize() throws IOException {
		captured(ADMIN, "screens/admin#1/documents_{id}.png");
		Path full = file("screens/admin#1/documents_{id}.png");
		Path thumb = file("screens/admin#1/documents_{id}_thumb.jpg");
		assertThat(service.find(SCREEN, ADMIN, "thumb", ME)).isEqualTo(thumb);
		assertThat(service.find(SCREEN, ADMIN, "full", ME)).isEqualTo(full);
	}

	@Test
	@DisplayName("작은 사진이 없는 예전 결과는 원래 사진으로 대신한다")
	void fallsBackToFull() throws IOException {
		captured(ADMIN, "screens/admin#1/.jpg");
		Path full = file("screens/admin#1/.jpg");
		assertThat(service.find(SCREEN, ADMIN, "thumb", ME)).isEqualTo(full);
	}

	@Test
	@DisplayName("고른 역할의 사진이 없으면 다른 역할의 사진이 있어도 CAPTURE_NOT_FOUND")
	void doesNotUseOtherRole() throws IOException {
		captured(ADMIN, "screens/admin#1/documents.png");
		file("screens/admin#1/documents.png");
		captured(STAFF, null);
		assertRejected(STAFF, "thumb", ME, ViewErrorCode.CAPTURE_NOT_FOUND);
	}

	@Test
	@DisplayName("남의 화면이거나 없는 화면이면 CAPTURE_NOT_FOUND")
	void rejectsOthersScreen() throws IOException {
		captured(ADMIN, "screens/admin#1/documents.png");
		file("screens/admin#1/documents.png");
		assertRejected(ADMIN, "full", 8L, ViewErrorCode.CAPTURE_NOT_FOUND);
		when(screens.findById(SCREEN)).thenReturn(Optional.empty());
		assertRejected(ADMIN, "full", ME, ViewErrorCode.CAPTURE_NOT_FOUND);
	}

	@Test
	@DisplayName("DB에는 있는데 파일이 없으면 CAPTURE_NOT_FOUND")
	void rejectsMissingFile() {
		captured(ADMIN, "screens/admin#1/documents.png");
		assertRejected(ADMIN, "full", ME, ViewErrorCode.CAPTURE_NOT_FOUND);
	}

	@Test
	@DisplayName("결과 폴더 밖의 경로는 파일이 있어도 열지 않는다")
	void rejectsOutsidePath() throws IOException {
		captured(ADMIN, "../secret.png");
		Files.write(root.resolve("secret.png"), new byte[] { 1 });
		assertRejected(ADMIN, "full", ME, ViewErrorCode.CAPTURE_NOT_FOUND);
	}

	@Test
	@DisplayName("size가 다른 값이면 VALIDATION_ERROR")
	void rejectsUnknownSize() {
		assertRejected(ADMIN, "big", ME, CommonErrorCode.VALIDATION_ERROR);
	}
}
