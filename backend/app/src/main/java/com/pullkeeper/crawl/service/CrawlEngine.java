package com.pullkeeper.crawl.service;

import com.pullkeeper.common.crypto.AccountPasswordCipher;
import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.project.entity.RunMode;
import com.pullkeeper.project.entity.TargetAccount;
import com.pullkeeper.project.service.TargetRoleReader;
import com.pullkeeper.project.service.TargetRoleReader.RoleAccounts;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 수집 엔진을 다른 프로세스로 실행하고 끝날 때까지 지켜본다 (2.4.3, C.6). 엔진의 Main을 직접 부르지 않는다 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CrawlEngine {

	private static final String PID_FILE = "engine.pid";

	private final CrawlerProperties properties;
	private final TargetRoleReader roleReader;
	private final AccountPasswordCipher cipher;
	private final JsonMapper json;

	private volatile Process running;

	/** 정상으로 끝나면 그냥 돌아온다. 결과 파일은 run.getResultDir()에 있다 */
	void run(CrawlRun run, Consumer<Map<String, Object>> onProgress) throws IOException, InterruptedException {
		Path jar = findJar();
		Path dir = Path.of(run.getResultDir());
		List<RoleAccounts> roles = roleReader.activeRoles(run.getProjectId());
		Files.createDirectories(dir);
		try {
			json.writeValue(dir.resolve("config.json"), config(run, roles));
			ProcessBuilder builder = new ProcessBuilder(
					Path.of(System.getProperty("java.home"), "bin", "java").toString(),
					"-Dfile.encoding=UTF-8", "-jar", jar.toString(), dir.resolve("config.json").toString())
					.directory(dir.toFile())
					.redirectErrorStream(true)
					.redirectOutput(dir.resolve("engine.log").toFile());
			// 단어 사전(profiles)은 레포에서는 target 옆에, 배포할 때는 jar 옆에 둔다
			Path besideTarget = jar.getParent().resolveSibling("profiles");
			builder.environment().put("APIMAPPER_ROOT",
					(Files.isDirectory(besideTarget) ? besideTarget : jar.resolveSibling("profiles")).getParent().toString());
			running = builder.start();
			Files.writeString(dir.resolve(PID_FILE), String.valueOf(running.pid()));
			watch(running, dir, roles, onProgress);
		} finally {
			stop();
			Files.deleteIfExists(dir.resolve(PID_FILE));
			deleteConfig(dir);
		}
	}

	private void watch(Process process, Path dir, List<RoleAccounts> roles, Consumer<Map<String, Object>> onProgress)
			throws InterruptedException {
		long startedAt = System.nanoTime();
		while (!process.waitFor(properties.poll().toMillis(), TimeUnit.MILLISECONDS)) {
			String phase = readProgress(dir, roles, onProgress);
			if (System.nanoTime() - startedAt > properties.timeLimit().toNanos()) {
				throw new CrawlFailedException("시간 상한 " + properties.timeLimit().toMinutes() + "분을 넘어 중단했습니다.");
			}
			// 재호출과 삭제 단계는 정상이어도 오래 기록하지 않을 수 있어 시간 상한으로만 막는다
			if ("crawl".equals(phase) && idleMillis(dir) > properties.stallLimit().toMillis()) {
				throw new CrawlFailedException("엔진이 " + properties.stallLimit().toMinutes() + "분 동안 반응이 없어 중단했습니다.");
			}
		}
		readProgress(dir, roles, onProgress);
		if (process.exitValue() != 0) {
			throw new CrawlFailedException("엔진이 오류로 끝났습니다. 결과 폴더의 engine.log를 확인하세요.");
		}
		if (!Files.exists(dir.resolve("inventory.json"))) {
			throw new CrawlFailedException("엔진이 결과를 남기지 않았습니다.");
		}
	}

	/** 엔진 설정 파일. 비밀번호가 그대로 들어가므로 실행이 끝나면 지운다 */
	private Map<String, Object> config(CrawlRun run, List<RoleAccounts> roles) {
		boolean full = run.getRunMode() == RunMode.FULL;
		String target = (String) run.getConfigSnapshotJson().get("targetBaseUrl");
		int lowest = roles.stream().filter(r -> !r.role().isAnonymous()).mapToInt(r -> r.role().getRankLevel()).max().orElse(0);
		List<Map<String, Object>> engineRoles = new ArrayList<>();
		for (RoleAccounts r : roles) {
			if (r.role().isAnonymous()) {
				engineRoles.add(Map.of("name", r.role().getRoleKey(), "level", 0));
				continue;
			}
			// 우리는 1이 가장 높고 엔진은 클수록 높다
			for (TargetAccount a : r.accounts()) {
				engineRoles.add(Map.of("name", engineName(r, a), "level", lowest - r.role().getRankLevel() + 1,
						"username", a.getLoginId(), "password", decrypt(a)));
			}
		}
		Map<String, Object> config = new LinkedHashMap<>();
		config.put("target", target);
		config.put("outDir", run.getResultDir());
		config.put("roles", engineRoles);
		config.put("login", Map.of("successNotUrlContains", "login"));
		config.put("crawl", Map.of(
				"maxPagesPerRole", 150, "maxActionsPerRole", 1200, "maxMinutesPerRole", 25, "parallelRoles", 4,
				"denyUrlPatterns", denyPatterns(target, (List<?>) run.getConfigSnapshotJson().get("excludedPaths")),
				"submitForms", full, "destructivePhase", full, "disposableAccount", full));
		config.put("discover", Map.of("useKatana", false));
		config.put("replay", Map.of("allowUnsafeMethods", full));
		return config;
	}

	/** 엔진은 주소에 이 글자가 들어 있으면 가지 않는다. /a가 /api까지 막지 않게 호스트를 붙인다 */
	static List<String> denyPatterns(String target, List<?> excludedPaths) {
		URI uri = URI.create(target);
		String origin = uri.getScheme() + "://" + uri.getRawAuthority();
		return Stream.concat(Stream.of("/logout"), excludedPaths.stream().map(String::valueOf)
				.map(p -> p.replaceAll("\\*+$", ""))
				.map(p -> p.startsWith("/") ? origin + p : p)).toList();
	}

	/** 같은 역할에 계정이 여럿일 수 있어 역할 키#계정 번호로 적는다. 결과 파일에도 이 이름으로 나온다 */
	private static String engineName(RoleAccounts r, TargetAccount a) {
		return r.role().getRoleKey() + "#" + a.getId();
	}

	private String decrypt(TargetAccount account) {
		try {
			return cipher.decrypt(account.getPasswordEnc());
		} catch (IllegalStateException e) {
			throw new CrawlFailedException("테스트 계정의 비밀번호를 다시 등록하세요.");
		}
	}

	/** status.json을 읽어 CRAWL-003의 모양으로 넘긴다. 아직 없거나 쓰는 중이면 이번 차례를 넘긴다 */
	private String readProgress(Path dir, List<RoleAccounts> roles, Consumer<Map<String, Object>> onProgress) {
		JsonNode status = read(dir.resolve("status.json"));
		if (status == null || !status.has("stage")) {
			return null;
		}
		String phase = status.get("stage").asString().split(":")[0];
		JsonNode finished = read(dir.resolve("03-crawls.json"));
		List<Map<String, Object>> roleProgress = roles.stream().map(r -> {
			List<String> names = r.role().isAnonymous() ? List.of(r.role().getRoleKey())
					: r.accounts().stream().map(a -> engineName(r, a)).toList();
			return Map.<String, Object>of("roleId", r.role().getId(),
					"state", roleState(names, status.path("roles"), finished),
					"screenCount", names.stream().mapToInt(n -> status.path("roles").path(n).path("pages").asInt(0)).max().orElse(0));
		}).toList();
		// 막은 주소는 엔진이 아직 기록하지 않는다 (3.8.4). 기록하기 시작하면 여기서 옮긴다
		onProgress.accept(Map.of("phase", phase, "roles", roleProgress, "blockedHosts", List.of()));
		return phase;
	}

	/** 엔진은 계정 하나가 끝날 때마다 03-crawls.json에 결과를 더한다 */
	static String roleState(List<String> names, JsonNode visiting, JsonNode finished) {
		int ended = 0;
		boolean ok = false;
		for (JsonNode one : finished == null ? List.<JsonNode>of() : finished) {
			if (names.contains(one.path("role").asString(""))) {
				ended++;
				ok |= one.path("ok").asBoolean(false);
			}
		}
		if (ended == names.size()) {
			return ok ? "DONE" : "FAILED";
		}
		return ended > 0 || names.stream().anyMatch(visiting::has) ? "RUNNING" : "WAITING";
	}

	private JsonNode read(Path file) {
		try {
			return Files.exists(file) ? json.readTree(Files.readAllBytes(file)) : null;
		} catch (IOException | JacksonException e) {
			return null;
		}
	}

	private static long idleMillis(Path dir) {
		long last = Stream.of("status.json", "progress.log")
				.mapToLong(name -> dir.resolve(name).toFile().lastModified()).max().orElse(0);
		return System.currentTimeMillis() - last;
	}

	private Path findJar() {
		if (properties.jar() != null && !properties.jar().isBlank()) {
			Path jar = Path.of(properties.jar()).toAbsolutePath().normalize();
			if (Files.exists(jar)) {
				return jar;
			}
		} else {
			// 서버를 backend, backend/app, 레포 맨 위 중 어디서 켜도 찾는다
			for (String base : new String[] { "", "..", "backend" }) {
				Path jar = Path.of(base, "crawler", "target", "crawler.jar").toAbsolutePath().normalize();
				if (Files.exists(jar)) {
					return jar;
				}
			}
		}
		throw new CrawlFailedException("엔진이 준비되지 않았습니다. HANDOFF.md의 \"구조 파악 엔진\"대로 먼저 빌드하세요.");
	}

	/** 서버가 갑자기 꺼지면 엔진은 남아 대상 웹을 계속 부른다. 다시 켜질 때 그 엔진을 끄고 설정 파일을 지운다 */
	void cleanUp(Path dir) {
		Path pidFile = dir.resolve(PID_FILE);
		try {
			if (Files.exists(pidFile)) {
				Instant written = Files.getLastModifiedTime(pidFile).toInstant();
				// 번호는 다른 프로그램이 다시 쓸 수 있어, 그때 시작한 것이 맞는지 확인한다
				ProcessHandle.of(Long.parseLong(Files.readString(pidFile)))
						.filter(p -> p.info().startInstant()
								.filter(s -> Duration.between(s, written).abs().toSeconds() < 5).isPresent())
						.ifPresent(CrawlEngine::kill);
				Files.delete(pidFile);
			}
		} catch (IOException | NumberFormatException e) {
			log.warn("남은 엔진을 확인하지 못했습니다: {}", dir, e);
		}
		deleteConfig(dir);
	}

	private void deleteConfig(Path dir) {
		try {
			Files.deleteIfExists(dir.resolve("config.json"));
		} catch (IOException e) {
			log.error("비밀번호가 든 엔진 설정 파일을 지우지 못했습니다. 직접 지우세요: {}", dir, e);
		}
	}

	/** 엔진만 끄면 크로미움이 남으므로 자식 프로세스까지 끈다. 서버가 꺼질 때도 부른다 */
	@PreDestroy
	void stop() {
		Process process = running;
		if (process == null || !process.isAlive()) {
			return;
		}
		kill(process.toHandle());
	}

	private static void kill(ProcessHandle process) {
		List<ProcessHandle> children = process.descendants().toList();
		process.destroyForcibly();
		children.forEach(ProcessHandle::destroyForcibly);
		process.onExit().orTimeout(5, TimeUnit.SECONDS).exceptionally(e -> process).join();
	}
}
