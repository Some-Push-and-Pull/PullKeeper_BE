package com.pullkeeper.project.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.pullkeeper.project.entity.RunMode;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** PROJ-004 요청의 빈 칸과 길이만 확인 (2.1.3) */
class ProjectUpdateRequestTest {

	private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

	/** 잘못된 칸이 그 칸 하나뿐인지 확인 */
	private static void assertInvalid(ProjectUpdateRequest request, String field) {
		assertThat(VALIDATOR.validate(request)).extracting(v -> v.getPropertyPath().toString()).containsExactly(field);
	}

	@Test
	@DisplayName("모든 칸은 보내지 않아도 되고, 제외 범위는 빈 목록도 된다")
	void acceptsMissing() {
		assertThat(VALIDATOR.validate(new ProjectUpdateRequest(null, null, null, null))).isEmpty();
		assertThat(VALIDATOR.validate(new ProjectUpdateRequest("p".repeat(100), "http://a.test", List.of(), RunMode.FULL)))
				.isEmpty();
	}

	@Test
	@DisplayName("제외 범위는 50개, 한 줄에 500자까지 된다")
	void limitsExcludedPaths() {
		String longest = "/" + "a".repeat(499);
		assertThat(VALIDATOR.validate(new ProjectUpdateRequest(null, null, Collections.nCopies(50, longest), null))).isEmpty();
		assertInvalid(new ProjectUpdateRequest(null, null, Collections.nCopies(51, "/admin"), null), "excludedPaths");
		assertInvalid(new ProjectUpdateRequest(null, null, List.of("/admin", longest + "a"), null),
				"excludedPaths[1].<list element>");
	}

	@Test
	@DisplayName("보낸 칸이 비었거나 너무 길면 그 칸이 걸린다")
	void rejectsInvalid() {
		assertInvalid(new ProjectUpdateRequest("", null, null, null), "name");
		assertInvalid(new ProjectUpdateRequest(" \n ", null, null, null), "name");
		// 한글 자판의 넓은 공백(전각)
		assertInvalid(new ProjectUpdateRequest("\u3000", null, null, null), "name");
		assertInvalid(new ProjectUpdateRequest("p".repeat(101), null, null, null), "name");
		assertInvalid(new ProjectUpdateRequest(null, "http://" + "a".repeat(494), null, null), "targetBaseUrl");
		assertInvalid(new ProjectUpdateRequest(null, null, List.of("/admin", " "), null),
				"excludedPaths[1].<list element>");
	}
}
