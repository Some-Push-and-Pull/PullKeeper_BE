-- ERD v0.16에 맞춘다. V1은 ERD v0.8이다.

-- 회원은 아이디로 로그인한다. 실패 횟수와 잠금은 Redis에 둔다 (1.1.2)
ALTER TABLE `users` ADD COLUMN `login_id` VARCHAR(20) NULL COMMENT '아이디' AFTER `public_id`;
-- 이미 만든 개발용 회원에 아이디를 채운다
UPDATE `users` SET `login_id` = IF(`email` = 'dev@pullkeeper.local', 'dev_user', CONCAT('user_', `id`));
ALTER TABLE `users`
  MODIFY COLUMN `public_id` CHAR(36) NOT NULL COMMENT 'UUID',
  MODIFY COLUMN `login_id` VARCHAR(20) NOT NULL COMMENT '아이디',
  DROP INDEX `uk_users_3`,
  DROP COLUMN `name`,
  DROP COLUMN `failed_login_count`,
  DROP COLUMN `locked_until`,
  ADD CONSTRAINT `uk_users_login_id` UNIQUE (`login_id`);

ALTER TABLE `target_sessions`
  MODIFY COLUMN `auth_type` ENUM('BEARER','COOKIE','COOKIE_CSRF') NULL COMMENT '인증 방식',
  ADD COLUMN `storage_state_enc` MEDIUMBLOB NULL COMMENT '암호화 세션 상태 파일' AFTER `csrf_token_enc`;

ALTER TABLE `access_expectations`
  MODIFY COLUMN `expected` ENUM('ALLOWED','DENIED') NOT NULL COMMENT '고른 답';

ALTER TABLE `ui_elements`
  ADD COLUMN `kind` VARCHAR(20) NULL COMMENT '요소 종류' AFTER `screen_role_view_id`;

ALTER TABLE `exchanges`
  MODIFY COLUMN `block_reason` ENUM('DANGEROUS','SAFE_MODE','EXCLUDED') NULL COMMENT '막은 이유';

ALTER TABLE `manual_requests`
  ADD COLUMN `time_ms` INT NULL COMMENT '원본 응답 시간' AFTER `res_body_file_key`;

-- 이미 있는 줄은 고치지 않은 것으로 채우고, 새 줄은 서버가 값을 넣게 기본값을 없앤다
ALTER TABLE `manual_sends`
  ADD COLUMN `is_modified` BOOL NOT NULL DEFAULT FALSE COMMENT '고침 여부' AFTER `target_account_id`,
  ADD COLUMN `before_body_file_key` VARCHAR(500) NULL COMMENT '바꾸기 전 본문 경로' AFTER `error_message`,
  ADD COLUMN `cleanup_status` ENUM('PENDING','CLEANED','CUSTOMER_CHECK') NULL COMMENT '정리 상태' AFTER `before_body_file_key`,
  ADD COLUMN `change_removed_at` DATETIME NULL COMMENT '변경 내역에서 뺀 일시' AFTER `cleanup_status`;
ALTER TABLE `manual_sends` ALTER COLUMN `is_modified` DROP DEFAULT;
