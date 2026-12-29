-- 같은 API도 화면마다 결과가 다를 수 있어 그 화면에서 받은 응답 코드를 따로 둔다 (3.5.1, 4.1.1)
ALTER TABLE `screen_endpoints`
  ADD COLUMN `status_code` INT NULL COMMENT '응답 코드. 0은 응답 없음, NULL은 보내지 않음' AFTER `trigger_kind`;
