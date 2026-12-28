package com.pullkeeper.view.service;

import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.project.service.ProjectAccess;
import com.pullkeeper.view.ViewErrorCode;
import com.pullkeeper.view.dto.ScreenLabelRequest;
import com.pullkeeper.view.dto.ScreenLabelResponse;
import com.pullkeeper.view.entity.ScreenLabel;
import com.pullkeeper.view.repository.ScreenLabelRepository;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 화면 이름 붙이기와 지우기 (4.1.5). 실행이 아니라 프로젝트에 저장해 다시 탐색해도 유지 */
@Service
@RequiredArgsConstructor
public class ScreenLabelService {

	private final ScreenLabelRepository labels;
	private final ProjectAccess projectAccess;

	/** 프로젝트를 잠가 동시에 들어온 같은 이름도 차례로 확인 */
	@Transactional
	public ScreenLabelResponse save(Long projectId, ScreenLabelRequest request, Long userId) {
		projectAccess.requireOwnedForUpdate(projectId, userId);
		String route = request.routeTemplate();
		Optional<ScreenLabel> current = labels.findByProjectIdAndRouteTemplate(projectId, route);
		if (request.name() == null || request.name().isBlank()) {
			current.ifPresent(labels::delete);
			return new ScreenLabelResponse(route, null);
		}

		String name = request.name().strip();
		labels.findByProjectIdAndName(projectId, name)
				.filter(label -> !label.getRouteTemplate().equals(route))
				.ifPresent(label -> {
					throw new BusinessException(ViewErrorCode.SCREEN_LABEL_DUPLICATED, "projectId=" + projectId);
				});
		current.ifPresentOrElse(label -> label.rename(name, userId),
				() -> labels.save(ScreenLabel.builder()
						.projectId(projectId)
						.routeTemplate(route)
						.name(name)
						.updatedBy(userId)
						.build()));
		return new ScreenLabelResponse(route, name);
	}
}
