package com.pullkeeper.view.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** VIEW-006 요청. name이 null이거나 비어 있으면 이름 지우기 */
public record ScreenLabelRequest(
		@NotBlank(message = "화면 주소를 입력하세요.") @Size(max = 500, message = "500자까지 쓸 수 있습니다.") String routeTemplate,
		@Size(max = 40, message = "40자까지 쓸 수 있습니다.") String name) {
}
