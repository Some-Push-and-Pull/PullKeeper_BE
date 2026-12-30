package com.pullkeeper.project.dto;

import com.pullkeeper.project.entity.RunMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/** PROJ-004 요청. 보내지 않은 칸은 null이고, 저장된 값을 그대로 둠 */
public record ProjectUpdateRequest(
		@Pattern(regexp = "(?sU).*\\S.*", message = "프로젝트 이름을 입력하세요.")
		@Size(max = 100, message = "100자까지 쓸 수 있습니다.") String name,
		@Size(max = 500, message = "500자까지 쓸 수 있습니다.") String targetBaseUrl,
		@Size(max = 50, message = "50개까지 넣을 수 있습니다.")
		List<@NotBlank(message = "빈 경로는 넣을 수 없습니다.")
				@Size(max = 500, message = "500자까지 쓸 수 있습니다.") String> excludedPaths,
		RunMode defaultRunMode) {
}
