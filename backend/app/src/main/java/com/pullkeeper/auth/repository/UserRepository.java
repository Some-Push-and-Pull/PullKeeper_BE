package com.pullkeeper.auth.repository;

import com.pullkeeper.auth.entity.User;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {

	Optional<User> findByLoginId(String loginId);

	boolean existsByLoginId(String loginId);

	Optional<User> findByEmail(String email);

	boolean existsByEmail(String email);

	Optional<User> findByPublicId(String publicId);
}
