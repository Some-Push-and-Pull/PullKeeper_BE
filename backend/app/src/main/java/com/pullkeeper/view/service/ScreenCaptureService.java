package com.pullkeeper.view.service;

import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.common.exception.CommonErrorCode;
import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.crawl.service.CrawlRunAccess;
import com.pullkeeper.view.ViewErrorCode;
import com.pullkeeper.view.entity.Screen;
import com.pullkeeper.view.entity.ScreenRoleView;
import com.pullkeeper.view.repository.ScreenRepository;
import com.pullkeeper.view.repository.ScreenRoleViewRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 역할별 화면 사진 파일 찾기 (4.1.4, 4.3.2) */
@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class ScreenCaptureService {

	private final CrawlRunAccess runAccess;
	private final ScreenRepository screens;
	private final ScreenRoleViewRepository screenRoleViews;

	/** 화면이 없거나, 남의 것이거나, 그 역할의 사진이 없으면 모두 같은 404. 다른 역할의 사진으로 대신하지 않음 */
	public Path find(Long screenId, Long roleId, String size, Long userId) {
		if (!size.equals("thumb") && !size.equals("full")) {
			throw new BusinessException(CommonErrorCode.VALIDATION_ERROR, "size");
		}
		String where = "screenId=" + screenId + " roleId=" + roleId;
		CrawlRun run = screens.findById(screenId).map(Screen::getCrawlRunId)
				.flatMap(runId -> runAccess.findOwned(runId, userId))
				.orElseThrow(() -> new BusinessException(ViewErrorCode.CAPTURE_NOT_FOUND, where));
		String key = screenRoleViews.findByScreenIdAndTargetRoleId(screenId, roleId).map(ScreenRoleView::getCaptureFileKey)
				.orElseThrow(() -> new BusinessException(ViewErrorCode.CAPTURE_NOT_FOUND, where));

		Path dir = Path.of(run.getResultDir()).normalize();
		Path full = dir.resolve(key).normalize();
		if (!full.startsWith(dir)) {
			log.error("결과 폴더 밖의 캡처 경로 {}", where);
			throw new BusinessException(ViewErrorCode.CAPTURE_NOT_FOUND, where);
		}
		if (size.equals("thumb")) {
			Path thumb = dir.resolve(key.replaceFirst("\\.[^./]+$", "") + "_thumb.jpg").normalize();
			// T92 전에 만든 결과에는 작은 사진이 없어 원래 사진으로 대신함
			if (Files.isRegularFile(thumb)) {
				return thumb;
			}
		}
		if (!Files.isRegularFile(full)) {
			log.warn("DB에는 있지만 파일이 없는 캡처 {}", where);
			throw new BusinessException(ViewErrorCode.CAPTURE_NOT_FOUND, where);
		}
		return full;
	}
}
