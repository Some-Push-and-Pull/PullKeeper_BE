package com.pullkeeper.crawl.service;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * application.yaml의 app.crawler.
 *
 * @param jar           엔진 jar. 비우면 레포에서 빌드한 것을 찾는다
 * @param resultRoot    결과 폴더를 만들 곳. 토큰이 든 결과가 쌓이므로 레포 밖에 둔다
 * @param runnableHosts 실행해도 되는 웹의 호스트. 비우면 어디에도 실행하지 않는다
 * @param poll          상태를 읽는 간격
 * @param timeLimit     한 실행의 시간 상한
 * @param stallLimit    크롤 중에 기록이 이만큼 없으면 멈춘 것으로 본다
 */
@ConfigurationProperties("app.crawler")
public record CrawlerProperties(String jar, Path resultRoot, List<String> runnableHosts, Duration poll,
		Duration timeLimit, Duration stallLimit) {
}
