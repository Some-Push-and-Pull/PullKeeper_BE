package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.project.ProjectErrorCode;
import com.pullkeeper.project.service.ProjectAccess;
import com.pullkeeper.view.ViewErrorCode;
import com.pullkeeper.view.dto.ScreenLabelRequest;
import com.pullkeeper.view.dto.ScreenLabelResponse;
import com.pullkeeper.view.entity.ScreenLabel;
import com.pullkeeper.view.repository.ScreenLabelRepository;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 스프링과 DB 없이 화면 이름의 저장, 변경, 지우기 규칙만 확인 (4.1.5) */
class ScreenLabelServiceTest {

	private static final Long PROJECT = 1L;
	private static final Long ME = 7L;
	private static final String ROUTE = "/documents/{id}";

	private final ScreenLabelRepository labels = mock(ScreenLabelRepository.class);
	private final ProjectAccess projectAccess = mock(ProjectAccess.class);
	private final ScreenLabelService service = new ScreenLabelService(labels, projectAccess);

	private ScreenLabel exists(String route, String name) {
		ScreenLabel label = ScreenLabel.builder().projectId(PROJECT).routeTemplate(route).name(name).updatedBy(1L).build();
		when(labels.findByProjectIdAndRouteTemplate(PROJECT, route)).thenReturn(Optional.of(label));
		when(labels.findByProjectIdAndName(PROJECT, name)).thenReturn(Optional.of(label));
		return label;
	}

	private ScreenLabelResponse save(String name) {
		return service.save(PROJECT, new ScreenLabelRequest(ROUTE, name), ME);
	}

	@Test
	@DisplayName("이름이 없던 화면이면 앞뒤 공백을 떼고 새로 저장한다")
	void savesNewName() {
		assertThat(save(" 문서 상세 ")).isEqualTo(new ScreenLabelResponse(ROUTE, "문서 상세"));

		ArgumentCaptor<ScreenLabel> saved = ArgumentCaptor.forClass(ScreenLabel.class);
		verify(labels).save(saved.capture());
		assertThat(saved.getValue().getProjectId()).isEqualTo(PROJECT);
		assertThat(saved.getValue().getRouteTemplate()).isEqualTo(ROUTE);
		assertThat(saved.getValue().getName()).isEqualTo("문서 상세");
		assertThat(saved.getValue().getUpdatedBy()).isEqualTo(ME);
	}

	@Test
	@DisplayName("이미 이름이 있는 화면이면 새로 만들지 않고 이름과 수정한 회원을 바꾼다")
	void renames() {
		ScreenLabel label = exists(ROUTE, "문서 상세");
		save("문서 보기");
		assertThat(label.getName()).isEqualTo("문서 보기");
		assertThat(label.getUpdatedBy()).isEqualTo(ME);
		verify(labels, never()).save(any());
	}

	@Test
	@DisplayName("같은 화면에 같은 이름을 다시 저장하는 것은 중복이 아니다")
	void allowsSameNameOnSameScreen() {
		exists(ROUTE, "문서 상세");
		assertThat(save("문서 상세").name()).isEqualTo("문서 상세");
	}

	@Test
	@DisplayName("다른 화면이 쓰는 이름이면 저장하지 않고 중복 에러를 던진다")
	void rejectsDuplicatedName() {
		exists("/documents", "문서");
		assertThatThrownBy(() -> save("문서")).isInstanceOfSatisfying(BusinessException.class,
				e -> assertThat(e.getErrorCode()).isEqualTo(ViewErrorCode.SCREEN_LABEL_DUPLICATED));
		verify(labels, never()).save(any());
	}

	@Test
	@DisplayName("이름이 null이거나 비어 있으면 지운다. 원래 없었으면 아무 일도 하지 않는다")
	void deletes() {
		assertThat(save(null)).isEqualTo(new ScreenLabelResponse(ROUTE, null));
		verify(labels, never()).delete(any());

		ScreenLabel label = exists(ROUTE, "문서 상세");
		assertThat(save(" ")).isEqualTo(new ScreenLabelResponse(ROUTE, null));
		verify(labels).delete(label);
	}

	@Test
	@DisplayName("내 프로젝트가 아니면 화면 이름을 조회하지도 않는다")
	void rejectsOthersProject() {
		when(projectAccess.requireOwnedForUpdate(PROJECT, ME))
				.thenThrow(new BusinessException(ProjectErrorCode.PROJECT_NOT_FOUND));
		assertThatThrownBy(() -> save("문서")).isInstanceOf(BusinessException.class);
		verifyNoInteractions(labels);
	}
}
