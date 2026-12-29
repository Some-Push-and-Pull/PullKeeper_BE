package com.pullkeeper.view.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.view.service.ScreenCaptureService;
import com.pullkeeper.view.service.ScreenDetailService;
import com.pullkeeper.view.service.ScreenListService;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;

class ScreenControllerTest {

	@ParameterizedTest
	@CsvSource({ "documents.png, image/png", "documents_thumb.jpg, image/jpeg" })
	@DisplayName("사진은 파일에 맞는 형식과 본인 브라우저에만 하루 남기는 설정으로 내려 준다")
	void captureHeaders(String name, String type) {
		User me = mock(User.class);
		when(me.getId()).thenReturn(7L);
		ScreenCaptureService captures = mock(ScreenCaptureService.class);
		when(captures.find(101L, 5L, "thumb", 7L)).thenReturn(Path.of(name));

		ResponseEntity<Resource> response = new ScreenController(mock(ScreenListService.class),
				mock(ScreenDetailService.class), captures).capture(me, 101L, 5L, "thumb");

		assertThat(response.getHeaders().getContentType()).hasToString(type);
		assertThat(response.getHeaders().getCacheControl()).isEqualTo("max-age=86400, private");
		assertThat(response.getBody().getFilename()).isEqualTo(name);
	}
}
