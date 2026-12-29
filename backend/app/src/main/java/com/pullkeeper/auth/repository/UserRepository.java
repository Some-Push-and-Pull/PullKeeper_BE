package com.pullkeeper.auth.repository;

import com.pullkeeper.auth.entity.User;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface UserRepository extends JpaRepository<User, Long> {

	Optional<User> findByLoginId(String loginId);

	boolean existsByLoginId(String loginId);

	Optional<User> findByEmail(String email);

	boolean existsByEmail(String email);

	Optional<User> findByPublicId(String publicId);

	/** 이 칸만 바꿈. 회원을 통째로 저장하면 그 사이에 바뀐 비밀번호를 예전 값으로 되돌릴 수 있음 */
	@Transactional
	@Modifying
	@Query("update User u set u.lastLoginAt = :loginAt where u.id = :id")
	void updateLastLoginAt(Long id, LocalDateTime loginAt);

	/** 직접 쓰는 조회문은 수정 시각을 저절로 바꾸지 않으므로 함께 적음 */
	@Transactional
	@Modifying
	@Query("update User u set u.passwordHash = :passwordHash, u.updatedAt = :updatedAt where u.id = :id")
	void updatePasswordHash(Long id, String passwordHash, LocalDateTime updatedAt);
}
