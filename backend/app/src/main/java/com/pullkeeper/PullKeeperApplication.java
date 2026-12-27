package com.pullkeeper;

import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class PullKeeperApplication {

	public static void main(String[] args) {
		// 날짜와 시각은 한국 시각으로 저장하고 내려 준다 (C.3)
		TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"));
		SpringApplication.run(PullKeeperApplication.class, args);
	}
}
