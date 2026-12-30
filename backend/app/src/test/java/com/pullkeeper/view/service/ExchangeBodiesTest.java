package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 임시 폴더의 더미 파일로 본문 읽기만 확인 */
class ExchangeBodiesTest {

	@TempDir Path root;
	private Path dir;
	private final ExchangeBodies bodies = new ExchangeBodies();

	@BeforeEach
	void setUp() throws Exception {
		dir = Files.createDirectories(root.resolve("run-1"));
		Files.createDirectories(dir.resolve("bodies"));
		Files.writeString(dir.resolve("bodies/1-res.txt"), "{\"title\":\"예시 문서\"}");
		Files.writeString(root.resolve("secret.txt"), "폴더 밖");
	}

	@Test
	@DisplayName("저장한 본문을 그대로 읽고, 저장하지 않은 본문은 null이다")
	void reads() {
		assertThat(bodies.read(dir.toString(), "bodies/1-res.txt", 1L)).isEqualTo("{\"title\":\"예시 문서\"}");
		assertThat(bodies.read(dir.toString(), null, 1L)).isNull();
	}

	@Test
	@DisplayName("파일이 지워졌으면 오류를 내지 않고 null이다")
	void missingFile() {
		assertThat(bodies.read(dir.toString(), "bodies/2-res.txt", 2L)).isNull();
	}

	@Test
	@DisplayName("결과 폴더 밖의 파일은 있어도 읽지 않는다")
	void outside() {
		assertThat(bodies.read(dir.toString(), "../secret.txt", 1L)).isNull();
		assertThat(bodies.read(dir.toString(), root.resolve("secret.txt").toString(), 1L)).isNull();
	}

	@Test
	@DisplayName("글자 중간에서 잘린 본문도 읽는다")
	void brokenCharacter() throws Exception {
		Files.write(dir.resolve("bodies/3-res.txt"), new byte[] { 'a', (byte) 0xF0, (byte) 0x9F });
		assertThat(bodies.read(dir.toString(), "bodies/3-res.txt", 3L)).startsWith("a");
	}
}
