-- ERD v0.8의 테이블 23개. 이미 적용된 파일은 고치지 말고 V2부터 새 파일을 추가한다.
-- 경로의 대소문자가 다르면 다른 API이므로 대소문자를 구분하는 정렬(as_cs)을 쓴다.

CREATE TABLE `users` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '진단웹 회원 ID',
  `public_id` CHAR(36) NOT NULL COMMENT '공개 식별자',
  `email` VARCHAR(255) NOT NULL COMMENT '이메일',
  `name` VARCHAR(50) NOT NULL COMMENT '이름(자동 발급)',
  `password_hash` VARCHAR(255) NOT NULL COMMENT '비밀번호 해시',
  `failed_login_count` INT NOT NULL COMMENT '로그인 실패 횟수',
  `locked_until` DATETIME NULL COMMENT '잠금 해제 일시',
  `last_login_at` DATETIME NULL COMMENT '마지막 로그인',
  `created_at` DATETIME NOT NULL COMMENT '생성 일시',
  `updated_at` DATETIME NOT NULL COMMENT '수정 일시',
  PRIMARY KEY (`id`),
  CONSTRAINT `uk_users_1` UNIQUE (`public_id`),
  CONSTRAINT `uk_users_2` UNIQUE (`email`),
  CONSTRAINT `uk_users_3` UNIQUE (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='진단웹 회원';

CREATE TABLE `projects` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '진단 프로젝트 ID',
  `name` VARCHAR(100) NOT NULL COMMENT '프로젝트명',
  `target_base_url` VARCHAR(500) NOT NULL COMMENT '대상 URL',
  `excluded_paths` JSON NULL COMMENT '진단 제외 경로',
  `default_run_mode` ENUM('SAFE','FULL') NOT NULL COMMENT '기본 실행 모드',
  `current_crawl_run_id` BIGINT NULL COMMENT '마지막 성공 실행 ID',
  `created_by` BIGINT NOT NULL COMMENT '생성 회원 ID',
  `created_at` DATETIME NOT NULL COMMENT '생성 일시',
  `updated_at` DATETIME NOT NULL COMMENT '수정 일시',
  PRIMARY KEY (`id`),
  CONSTRAINT `fk_projects_created_by` FOREIGN KEY (`created_by`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='진단 프로젝트';

CREATE TABLE `target_roles` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '대상 웹 역할 ID',
  `project_id` BIGINT NOT NULL COMMENT '프로젝트 ID',
  `role_key` VARCHAR(50) NOT NULL COMMENT '역할 키',
  `display_name` VARCHAR(50) NOT NULL COMMENT '표시 이름',
  `is_anonymous` BOOL NOT NULL COMMENT '비로그인 여부',
  `rank_level` INT NULL COMMENT '직급 순서 (1이 가장 높음)',
  `hidden_at` DATETIME NULL COMMENT '숨김 일시',
  PRIMARY KEY (`id`),
  CONSTRAINT `uk_target_roles` UNIQUE (`project_id`, `role_key`),
  CONSTRAINT `fk_target_roles_project_id` FOREIGN KEY (`project_id`) REFERENCES `projects` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='대상 웹 역할';

CREATE TABLE `target_accounts` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '테스트 계정 ID',
  `target_role_id` BIGINT NOT NULL COMMENT '역할 ID',
  `alias` VARCHAR(50) NOT NULL COMMENT '계정 별칭',
  `group_name` VARCHAR(100) NULL COMMENT '소속',
  `is_disposable` BOOL NOT NULL COMMENT '일회용 계정 여부',
  `login_id` VARCHAR(255) NOT NULL COMMENT '로그인 ID',
  `password_enc` VARBINARY(512) NOT NULL COMMENT '암호화 비밀번호',
  `hidden_at` DATETIME NULL COMMENT '숨김 일시',
  `created_at` DATETIME NOT NULL COMMENT '생성 일시',
  `updated_at` DATETIME NOT NULL COMMENT '수정 일시',
  PRIMARY KEY (`id`),
  CONSTRAINT `fk_target_accounts_target_role_id` FOREIGN KEY (`target_role_id`) REFERENCES `target_roles` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='테스트 계정';

CREATE TABLE `target_sessions` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '대상 웹 세션 ID',
  `target_account_id` BIGINT NOT NULL COMMENT '테스트 계정 ID',
  `auth_type` ENUM('BEARER','COOKIE','COOKIE_CSRF') NOT NULL COMMENT '인증 방식',
  `access_token_enc` VARBINARY(4096) NULL COMMENT '암호화 액세스 토큰',
  `cookies_enc` VARBINARY(8192) NULL COMMENT '암호화 쿠키',
  `csrf_token_enc` VARBINARY(1024) NULL COMMENT '암호화 CSRF 토큰',
  `obtained_at` DATETIME NOT NULL COMMENT '획득 일시',
  `expires_at` DATETIME NULL COMMENT '만료 일시',
  PRIMARY KEY (`id`),
  CONSTRAINT `fk_target_sessions_target_account_id` FOREIGN KEY (`target_account_id`) REFERENCES `target_accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='대상 웹 세션';

CREATE TABLE `target_privilege_fields` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '권한 값 칸 ID',
  `project_id` BIGINT NOT NULL COMMENT '프로젝트 ID',
  `source` ENUM('TOKEN','RESPONSE','HEADER','COOKIE','QUERY','BODY') NOT NULL COMMENT '찾은 곳',
  `host` VARCHAR(255) NOT NULL COMMENT '호스트',
  `method` VARCHAR(10) NOT NULL COMMENT '메서드',
  `path_template` VARCHAR(500) NOT NULL COMMENT '경로 틀',
  `field_name` VARCHAR(200) NOT NULL COMMENT '칸 이름',
  `status` ENUM('CANDIDATE','CONFIRMED','EXCLUDED') NOT NULL COMMENT '상태',
  `is_estimated` BOOL NOT NULL COMMENT '추정 여부',
  `is_manual` BOOL NOT NULL COMMENT '직접 추가 여부',
  `created_at` DATETIME NOT NULL COMMENT '생성 일시',
  `updated_at` DATETIME NOT NULL COMMENT '수정 일시',
  PRIMARY KEY (`id`),
  CONSTRAINT `fk_target_privilege_fields_project_id` FOREIGN KEY (`project_id`) REFERENCES `projects` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='권한 값이 있는 칸';

CREATE TABLE `target_privilege_values` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '역할별 권한 값 ID',
  `field_id` BIGINT NOT NULL COMMENT '권한 값 칸 ID',
  `target_role_id` BIGINT NOT NULL COMMENT '역할 ID',
  `value` VARCHAR(255) NOT NULL COMMENT '실제 값',
  PRIMARY KEY (`id`),
  CONSTRAINT `uk_target_privilege_values` UNIQUE (`field_id`, `target_role_id`, `value`),
  CONSTRAINT `fk_target_privilege_values_field_id` FOREIGN KEY (`field_id`) REFERENCES `target_privilege_fields` (`id`),
  CONSTRAINT `fk_target_privilege_values_target_role_id` FOREIGN KEY (`target_role_id`) REFERENCES `target_roles` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='역할별 권한 값';

CREATE TABLE `access_expectations` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '진단원이 고른 답 ID',
  `project_id` BIGINT NOT NULL COMMENT '프로젝트 ID',
  `target_role_id` BIGINT NOT NULL COMMENT '역할 ID',
  `host` VARCHAR(255) NOT NULL COMMENT '호스트',
  `method` VARCHAR(10) NOT NULL COMMENT '메서드',
  `path_template` VARCHAR(500) NOT NULL COMMENT '경로 틀',
  `expected` ENUM('ALLOWED','DENIED') NOT NULL COMMENT '맞는 결과',
  `updated_by` BIGINT NOT NULL COMMENT '수정 회원 ID',
  `updated_at` DATETIME NOT NULL COMMENT '수정 일시',
  PRIMARY KEY (`id`),
  CONSTRAINT `uk_access_expectations` UNIQUE (`target_role_id`, `host`, `method`, `path_template`),
  CONSTRAINT `fk_access_expectations_project_id` FOREIGN KEY (`project_id`) REFERENCES `projects` (`id`),
  CONSTRAINT `fk_access_expectations_target_role_id` FOREIGN KEY (`target_role_id`) REFERENCES `target_roles` (`id`),
  CONSTRAINT `fk_access_expectations_updated_by` FOREIGN KEY (`updated_by`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='진단원이 고른 답';

CREATE TABLE `crawl_runs` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '구조 파악 실행 ID',
  `project_id` BIGINT NOT NULL COMMENT '프로젝트 ID',
  `status` ENUM('QUEUED','RUNNING','DONE','CANCELED','FAILED') NOT NULL COMMENT '상태',
  `run_mode` ENUM('SAFE','FULL') NOT NULL COMMENT '실행 모드',
  `site_type` ENUM('SPA','SSR','HYBRID','UNDETERMINED') NULL COMMENT '사이트 유형',
  `tech_stack_json` JSON NULL COMMENT '기술 스택',
  `config_snapshot_json` JSON NOT NULL COMMENT '실행 당시 설정',
  `progress_json` JSON NULL COMMENT '진행 상황',
  `stop_reason` VARCHAR(100) NULL COMMENT '종료 이유',
  `result_dir` VARCHAR(300) NOT NULL COMMENT '결과 폴더',
  `error_message` VARCHAR(2000) NULL COMMENT '오류 메시지',
  `requested_by` BIGINT NOT NULL COMMENT '요청 회원 ID',
  `started_at` DATETIME NULL COMMENT '시작 일시',
  `finished_at` DATETIME NULL COMMENT '종료 일시',
  `created_at` DATETIME NOT NULL COMMENT '생성 일시',
  PRIMARY KEY (`id`),
  CONSTRAINT `fk_crawl_runs_project_id` FOREIGN KEY (`project_id`) REFERENCES `projects` (`id`),
  CONSTRAINT `fk_crawl_runs_requested_by` FOREIGN KEY (`requested_by`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='구조 파악 실행';

CREATE TABLE `screens` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '화면 ID',
  `crawl_run_id` BIGINT NOT NULL COMMENT '실행 ID',
  `route_template` VARCHAR(500) NOT NULL COMMENT '경로 틀',
  `segment_count` INT NOT NULL COMMENT '세그먼트 수',
  `sort_key` VARCHAR(600) NOT NULL COMMENT '정렬 키',
  PRIMARY KEY (`id`),
  CONSTRAINT `uk_screens` UNIQUE (`crawl_run_id`, `route_template`),
  CONSTRAINT `fk_screens_crawl_run_id` FOREIGN KEY (`crawl_run_id`) REFERENCES `crawl_runs` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='화면';

CREATE TABLE `screen_role_views` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '화면별 역할 진입 ID',
  `screen_id` BIGINT NOT NULL COMMENT '화면 ID',
  `target_role_id` BIGINT NOT NULL COMMENT '역할 ID',
  `access` ENUM('ENTERED','DENIED','LOGIN_REDIRECT','UNKNOWN') NOT NULL COMMENT '진입 결과',
  `is_estimated` BOOL NOT NULL COMMENT '추정 여부',
  `unknown_reason` VARCHAR(200) NULL COMMENT '미확인 이유',
  `redirect_to` VARCHAR(500) NULL COMMENT '리다이렉트 주소',
  `raw_url` VARCHAR(1000) NULL COMMENT '실제 주소',
  `blocked_urls_json` JSON NULL COMMENT '막힌 주소 목록',
  `capture_file_key` VARCHAR(500) NULL COMMENT '캡처 경로',
  `captured_at` DATETIME NULL COMMENT '캡처 시각',
  PRIMARY KEY (`id`),
  CONSTRAINT `uk_screen_role_views` UNIQUE (`screen_id`, `target_role_id`),
  CONSTRAINT `fk_screen_role_views_screen_id` FOREIGN KEY (`screen_id`) REFERENCES `screens` (`id`),
  CONSTRAINT `fk_screen_role_views_target_role_id` FOREIGN KEY (`target_role_id`) REFERENCES `target_roles` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='화면별 역할 진입';

CREATE TABLE `ui_elements` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '화면 요소 ID',
  `screen_role_view_id` BIGINT NOT NULL COMMENT '화면 역할 진입 ID',
  `text` VARCHAR(200) NULL COMMENT '요소 글자',
  `box_x` INT NULL COMMENT '요소 X',
  `box_y` INT NULL COMMENT '요소 Y',
  `box_w` INT NULL COMMENT '요소 너비',
  `box_h` INT NULL COMMENT '요소 높이',
  PRIMARY KEY (`id`),
  CONSTRAINT `fk_ui_elements_screen_role_view_id` FOREIGN KEY (`screen_role_view_id`) REFERENCES `screen_role_views` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='화면 요소';

CREATE TABLE `screen_edges` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '화면 이동 ID',
  `from_screen_id` BIGINT NOT NULL COMMENT '출발 화면 ID',
  `to_screen_id` BIGINT NOT NULL COMMENT '도착 화면 ID',
  `target_role_id` BIGINT NOT NULL COMMENT '역할 ID',
  `ui_element_id` BIGINT NULL COMMENT '요소 ID',
  `via_global_menu` BOOL NOT NULL COMMENT '왼쪽 메뉴 이동',
  `is_redirect` BOOL NOT NULL COMMENT '리다이렉트 여부',
  PRIMARY KEY (`id`),
  CONSTRAINT `fk_screen_edges_from_screen_id` FOREIGN KEY (`from_screen_id`) REFERENCES `screens` (`id`),
  CONSTRAINT `fk_screen_edges_to_screen_id` FOREIGN KEY (`to_screen_id`) REFERENCES `screens` (`id`),
  CONSTRAINT `fk_screen_edges_target_role_id` FOREIGN KEY (`target_role_id`) REFERENCES `target_roles` (`id`),
  CONSTRAINT `fk_screen_edges_ui_element_id` FOREIGN KEY (`ui_element_id`) REFERENCES `ui_elements` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='화면 이동';

CREATE TABLE `endpoints` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT 'API ID',
  `crawl_run_id` BIGINT NOT NULL COMMENT '실행 ID',
  `method` VARCHAR(10) NOT NULL COMMENT '메서드',
  `host` VARCHAR(255) NOT NULL COMMENT '호스트',
  `path_template` VARCHAR(500) NOT NULL COMMENT '경로 틀',
  `folder_path` VARCHAR(500) NOT NULL COMMENT '폴더 경로',
  `sort_key` VARCHAR(600) NOT NULL COMMENT '정렬 키',
  `is_verified` BOOL NOT NULL COMMENT '존재 확인 여부',
  `is_common` BOOL NOT NULL COMMENT '공통 요청 여부',
  PRIMARY KEY (`id`),
  CONSTRAINT `uk_endpoints` UNIQUE (`crawl_run_id`, `method`, `host`, `path_template`),
  CONSTRAINT `fk_endpoints_crawl_run_id` FOREIGN KEY (`crawl_run_id`) REFERENCES `crawl_runs` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='API';

CREATE TABLE `exchanges` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '요청 응답 예시 ID',
  `endpoint_id` BIGINT NOT NULL COMMENT 'API ID',
  `target_role_id` BIGINT NOT NULL COMMENT '역할 ID',
  `target_account_id` BIGINT NULL COMMENT '보낸 계정 ID',
  `kind` ENUM('CRAWLED','PROBE','CROSS_REPLAY','HORIZONTAL_REPLAY') NOT NULL COMMENT '요청 종류',
  `page_url` VARCHAR(1000) NULL COMMENT '부른 화면 주소',
  `url` VARCHAR(2000) NOT NULL COMMENT '요청 주소',
  `req_headers_json` JSON NOT NULL COMMENT '요청 헤더',
  `req_body_type` ENUM('NONE','JSON','FORM','MULTIPART','TEXT','BINARY') NOT NULL COMMENT '요청 본문 형식',
  `req_body_file_key` VARCHAR(500) NULL COMMENT '요청 본문 경로',
  `block_reason` ENUM('DANGEROUS','SAFE_MODE') NULL COMMENT '막은 이유',
  `status_code` INT NULL COMMENT '상태 코드',
  `res_headers_json` JSON NULL COMMENT '응답 헤더',
  `res_content_type` VARCHAR(100) NULL COMMENT '응답 형식',
  `res_size_bytes` INT NULL COMMENT '응답 크기',
  `res_truncated` BOOL NOT NULL COMMENT '응답 잘림 여부',
  `res_body_file_key` VARCHAR(500) NULL COMMENT '응답 본문 경로',
  `time_ms` INT NULL COMMENT '응답 시간',
  `recorded_at` DATETIME NOT NULL COMMENT '기록 일시',
  PRIMARY KEY (`id`),
  CONSTRAINT `fk_exchanges_endpoint_id` FOREIGN KEY (`endpoint_id`) REFERENCES `endpoints` (`id`),
  CONSTRAINT `fk_exchanges_target_role_id` FOREIGN KEY (`target_role_id`) REFERENCES `target_roles` (`id`),
  CONSTRAINT `fk_exchanges_target_account_id` FOREIGN KEY (`target_account_id`) REFERENCES `target_accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='요청 응답';

CREATE TABLE `screen_endpoints` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '화면 API 연결 ID',
  `screen_id` BIGINT NOT NULL COMMENT '화면 ID',
  `endpoint_id` BIGINT NOT NULL COMMENT 'API ID',
  `target_role_id` BIGINT NOT NULL COMMENT '역할 ID',
  `trigger_kind` ENUM('ENTRY','CLICK','SUBMIT','LOGIN') NOT NULL COMMENT '호출 계기',
  `ui_element_id` BIGINT NULL COMMENT '요소 ID',
  `exchange_id` BIGINT NULL COMMENT '요청 응답 ID',
  PRIMARY KEY (`id`),
  CONSTRAINT `fk_screen_endpoints_screen_id` FOREIGN KEY (`screen_id`) REFERENCES `screens` (`id`),
  CONSTRAINT `fk_screen_endpoints_endpoint_id` FOREIGN KEY (`endpoint_id`) REFERENCES `endpoints` (`id`),
  CONSTRAINT `fk_screen_endpoints_target_role_id` FOREIGN KEY (`target_role_id`) REFERENCES `target_roles` (`id`),
  CONSTRAINT `fk_screen_endpoints_ui_element_id` FOREIGN KEY (`ui_element_id`) REFERENCES `ui_elements` (`id`),
  CONSTRAINT `fk_screen_endpoints_exchange_id` FOREIGN KEY (`exchange_id`) REFERENCES `exchanges` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='화면 API 연결';

CREATE TABLE `endpoint_sources` (
  `endpoint_id` BIGINT NOT NULL COMMENT 'API ID',
  `source` ENUM('KATANA','PROBE','API_DOC','BROWSER','MANUAL') NOT NULL COMMENT '출처',
  PRIMARY KEY (`endpoint_id`, `source`),
  CONSTRAINT `fk_endpoint_sources_endpoint_id` FOREIGN KEY (`endpoint_id`) REFERENCES `endpoints` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='API 수집 출처';

CREATE TABLE `endpoint_params` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT 'API 파라미터 ID',
  `endpoint_id` BIGINT NOT NULL COMMENT 'API ID',
  `location` ENUM('PATH','QUERY','HEADER','COOKIE','BODY') NOT NULL COMMENT '위치',
  `name` VARCHAR(200) NOT NULL COMMENT '파라미터명',
  `value_type` VARCHAR(30) NULL COMMENT '값 형식',
  `is_required` BOOL NULL COMMENT '필수 여부',
  `example_value` VARCHAR(1000) NULL COMMENT '예시 값',
  PRIMARY KEY (`id`),
  CONSTRAINT `uk_endpoint_params` UNIQUE (`endpoint_id`, `location`, `name`),
  CONSTRAINT `fk_endpoint_params_endpoint_id` FOREIGN KEY (`endpoint_id`) REFERENCES `endpoints` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='API 파라미터';

CREATE TABLE `endpoint_role_access` (
  `endpoint_id` BIGINT NOT NULL COMMENT 'API ID',
  `target_role_id` BIGINT NOT NULL COMMENT '역할 ID',
  `result` ENUM('ALLOWED','UNAUTHORIZED','FORBIDDEN','UNKNOWN') NOT NULL COMMENT '호출 결과',
  `unknown_reason` ENUM('NOT_SENT','BAD_VALUE','NOT_FOUND','SERVER_ERROR','LOGIN_FAILED') NULL COMMENT '미확인 이유',
  `exchange_id` BIGINT NULL COMMENT '수직 판정 근거',
  `suspicion` ENUM('NONE','SUSPECT','CHECK','NOTE') NOT NULL COMMENT '권한 의심',
  `horizontal_result` ENUM('ALLOWED','DENIED','UNKNOWN') NULL COMMENT '수평 판정',
  `horizontal_exchange_id` BIGINT NULL COMMENT '수평 판정 근거',
  PRIMARY KEY (`endpoint_id`, `target_role_id`),
  CONSTRAINT `fk_endpoint_role_access_endpoint_id` FOREIGN KEY (`endpoint_id`) REFERENCES `endpoints` (`id`),
  CONSTRAINT `fk_endpoint_role_access_target_role_id` FOREIGN KEY (`target_role_id`) REFERENCES `target_roles` (`id`),
  CONSTRAINT `fk_endpoint_role_access_exchange_id` FOREIGN KEY (`exchange_id`) REFERENCES `exchanges` (`id`),
  CONSTRAINT `fk_endpoint_role_access_horizontal_exchange_id` FOREIGN KEY (`horizontal_exchange_id`) REFERENCES `exchanges` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='API 역할별 호출 가능';

CREATE TABLE `resource_owners` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '데이터 주인 ID',
  `crawl_run_id` BIGINT NOT NULL COMMENT '실행 ID',
  `resource_type` VARCHAR(100) NOT NULL COMMENT '데이터 종류',
  `resource_key` VARCHAR(200) NOT NULL COMMENT '데이터 번호',
  `target_account_id` BIGINT NOT NULL COMMENT '테스트 계정 ID',
  `certainty` ENUM('CONFIRMED','ESTIMATED') NOT NULL COMMENT '확정 여부',
  PRIMARY KEY (`id`),
  CONSTRAINT `fk_resource_owners_crawl_run_id` FOREIGN KEY (`crawl_run_id`) REFERENCES `crawl_runs` (`id`),
  CONSTRAINT `fk_resource_owners_target_account_id` FOREIGN KEY (`target_account_id`) REFERENCES `target_accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='데이터 주인';

CREATE TABLE `screen_labels` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '화면 이름 ID',
  `project_id` BIGINT NOT NULL COMMENT '프로젝트 ID',
  `route_template` VARCHAR(500) NOT NULL COMMENT '경로 틀',
  `name` VARCHAR(40) NOT NULL COMMENT '화면 이름',
  `updated_by` BIGINT NOT NULL COMMENT '수정 회원 ID',
  `updated_at` DATETIME NOT NULL COMMENT '수정 일시',
  PRIMARY KEY (`id`),
  CONSTRAINT `uk_screen_labels_1` UNIQUE (`project_id`, `route_template`),
  CONSTRAINT `uk_screen_labels_2` UNIQUE (`project_id`, `name`),
  CONSTRAINT `fk_screen_labels_project_id` FOREIGN KEY (`project_id`) REFERENCES `projects` (`id`),
  CONSTRAINT `fk_screen_labels_updated_by` FOREIGN KEY (`updated_by`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='화면 이름';

CREATE TABLE `manual_requests` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '담은 API ID',
  `project_id` BIGINT NOT NULL COMMENT '프로젝트 ID',
  `created_by` BIGINT NOT NULL COMMENT '담은 회원 ID',
  `target_role_id` BIGINT NOT NULL COMMENT '역할 ID',
  `is_custom` BOOL NOT NULL COMMENT '직접 만든 요청 여부',
  `method` VARCHAR(10) NOT NULL COMMENT '메서드',
  `host` VARCHAR(255) NOT NULL COMMENT '호스트',
  `path_template` VARCHAR(500) NOT NULL COMMENT '경로 틀',
  `param_names_json` JSON NULL COMMENT '파라미터 이름 목록',
  `url` VARCHAR(2000) NULL COMMENT '원본 요청 주소',
  `req_headers_json` JSON NULL COMMENT '원본 요청 헤더',
  `req_body_type` ENUM('NONE','JSON','FORM','MULTIPART','TEXT','BINARY') NULL COMMENT '원본 요청 본문 형식',
  `req_body_file_key` VARCHAR(500) NULL COMMENT '원본 요청 본문 경로',
  `status_code` INT NULL COMMENT '원본 상태 코드',
  `res_headers_json` JSON NULL COMMENT '원본 응답 헤더',
  `res_content_type` VARCHAR(100) NULL COMMENT '원본 응답 형식',
  `res_size_bytes` INT NULL COMMENT '원본 응답 크기',
  `res_truncated` BOOL NULL COMMENT '원본 응답 잘림 여부',
  `res_body_file_key` VARCHAR(500) NULL COMMENT '원본 응답 본문 경로',
  `verdict` ENUM('VULNERABLE','SAFE','HOLD') NULL COMMENT '판정',
  `check_item` VARCHAR(10) NULL COMMENT '점검 항목 번호',
  `removed_at` DATETIME NULL COMMENT '목록에서 뺀 일시',
  `created_at` DATETIME NOT NULL COMMENT '담은 일시',
  PRIMARY KEY (`id`),
  CONSTRAINT `fk_manual_requests_project_id` FOREIGN KEY (`project_id`) REFERENCES `projects` (`id`),
  CONSTRAINT `fk_manual_requests_created_by` FOREIGN KEY (`created_by`) REFERENCES `users` (`id`),
  CONSTRAINT `fk_manual_requests_target_role_id` FOREIGN KEY (`target_role_id`) REFERENCES `target_roles` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='수동 진단에 담은 API';

CREATE TABLE `manual_sends` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '수동 전송 기록 ID',
  `project_id` BIGINT NOT NULL COMMENT '프로젝트 ID',
  `manual_request_id` BIGINT NOT NULL COMMENT '담은 API ID',
  `user_id` BIGINT NOT NULL COMMENT '회원 ID',
  `method` VARCHAR(10) NOT NULL COMMENT '메서드',
  `path_template` VARCHAR(500) NOT NULL COMMENT '경로 틀',
  `endpoint_id` BIGINT NULL COMMENT 'API ID',
  `target_role_id` BIGINT NOT NULL COMMENT '역할 ID',
  `target_account_id` BIGINT NULL COMMENT '테스트 계정 ID',
  `url` VARCHAR(2000) NOT NULL COMMENT '요청 주소',
  `req_headers_json` JSON NOT NULL COMMENT '요청 헤더',
  `req_body_type` ENUM('NONE','JSON','FORM','MULTIPART','TEXT','BINARY') NOT NULL COMMENT '요청 본문 형식',
  `req_body_file_key` VARCHAR(500) NULL COMMENT '요청 본문 경로',
  `status_code` INT NULL COMMENT '상태 코드',
  `res_headers_json` JSON NULL COMMENT '응답 헤더',
  `res_content_type` VARCHAR(100) NULL COMMENT '응답 형식',
  `res_size_bytes` INT NULL COMMENT '응답 크기',
  `res_truncated` BOOL NOT NULL COMMENT '응답 잘림 여부',
  `res_body_file_key` VARCHAR(500) NULL COMMENT '응답 본문 경로',
  `time_ms` INT NULL COMMENT '응답 시간',
  `error_message` VARCHAR(1000) NULL COMMENT '오류 메시지',
  `sent_at` DATETIME NOT NULL COMMENT '전송 일시',
  PRIMARY KEY (`id`),
  CONSTRAINT `fk_manual_sends_project_id` FOREIGN KEY (`project_id`) REFERENCES `projects` (`id`),
  CONSTRAINT `fk_manual_sends_manual_request_id` FOREIGN KEY (`manual_request_id`) REFERENCES `manual_requests` (`id`),
  CONSTRAINT `fk_manual_sends_user_id` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
  CONSTRAINT `fk_manual_sends_endpoint_id` FOREIGN KEY (`endpoint_id`) REFERENCES `endpoints` (`id`),
  CONSTRAINT `fk_manual_sends_target_role_id` FOREIGN KEY (`target_role_id`) REFERENCES `target_roles` (`id`),
  CONSTRAINT `fk_manual_sends_target_account_id` FOREIGN KEY (`target_account_id`) REFERENCES `target_accounts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='수동 전송 기록';

-- projects와 crawl_runs가 서로를 가리켜서 마지막에 건다
ALTER TABLE `projects` ADD CONSTRAINT `fk_projects_current_crawl_run_id` FOREIGN KEY (`current_crawl_run_id`) REFERENCES `crawl_runs` (`id`);
