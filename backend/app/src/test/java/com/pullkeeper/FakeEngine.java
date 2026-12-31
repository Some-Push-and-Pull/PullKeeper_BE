package com.pullkeeper;

import java.nio.file.Files;
import java.nio.file.Path;

/** 테스트에서 진짜 엔진 대신 실행하는 프로그램. 대상 주소에 적은 글자대로 성공하거나 실패하거나 멈춘다 */
public class FakeEngine {

	public static void main(String[] args) throws Exception {
		if (args[0].equals("child")) {
			Thread.sleep(60_000);
			return;
		}
		Path config = Path.of(args[0]);
		Path dir = config.getParent();
		String text = Files.readString(config);
		Files.writeString(dir.resolve("seen.json"), text);
		String staff = text.replaceAll("(?s).*\"(role2#\\d+)\".*", "$1");
		Files.writeString(dir.resolve("03-crawls.json"), "[{\"role\":\"anonymous\",\"ok\":true}]");
		Files.writeString(dir.resolve("status.json"),
				"{\"stage\":\"crawl:x\",\"blockedHosts\":[{\"host\":\"fonts.example.com\",\"count\":2}],\"roles\":{\"anonymous\":{\"pages\":2},\"" + staff + "\":{\"pages\":7}}}");
		if (text.contains("/hang")) {
			String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
			Process child = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
					FakeEngine.class.getName(), "child").start();
			Files.writeString(dir.resolve("child.pid"), String.valueOf(child.pid()));
			Thread.sleep(60_000);
		}
		if (text.contains("/down")) {
			Files.writeString(dir.resolve("status.json"), "{\"stage\":\"crawl:x\",\"error\":\"대상 웹에 접속할 수 없습니다.\"}");
			System.exit(1);
		}
		if (text.contains("/fail")) {
			System.exit(1);
		}
		Files.writeString(dir.resolve("inventory.json"), "[]");
		Files.writeString(dir.resolve("screen-access.json"), "[]");
		Files.writeString(dir.resolve("03-exchanges.json"), "[]");
		Files.writeString(dir.resolve("04-replay.json"), "{\"results\":[],\"probes\":[]}");
		Files.writeString(dir.resolve("04-probe-exchanges.json"), "[]");
		System.exit(0);
	}
}
