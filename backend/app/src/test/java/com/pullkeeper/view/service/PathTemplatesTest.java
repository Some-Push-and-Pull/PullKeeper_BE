package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PathTemplatesTest {

	@Test
	@DisplayName("앞부분이 다른 API가 하나 섞여도 나머지는 공통 앞부분을 떼고 폴더로 묶는다")
	void oneOddPathDoesNotBreakFolders() {
		List<String> templates = new ArrayList<>(List.of("/account/withdraw"));
		for (String name : List.of("documents", "documents/{id}", "board", "polls", "users", "messages", "help", "org", "chat", "ops")) {
			templates.add("/api/" + name);
		}
		List<String> prefix = PathTemplates.commonPrefix(templates);
		assertThat(prefix).containsExactly("api");
		assertThat(PathTemplates.folderPath("/api/documents/{id}", prefix)).isEqualTo("/documents");
		assertThat(PathTemplates.folderPath("/account/withdraw", prefix)).isEqualTo("/account");
		assertThat(PathTemplates.endpointSortKey("/api/documents/{id}", prefix, "GET")).isEqualTo("documents/~id#1");
	}

	@Test
	@DisplayName("API가 없거나 하나뿐이어도 폴더 이름이 남는다")
	void keepsFolderName() {
		assertThat(PathTemplates.commonPrefix(List.of())).isEmpty();
		assertThat(PathTemplates.folderPath("/api/health", PathTemplates.commonPrefix(List.of("/api/health")))).isEqualTo("/health");
	}
}
