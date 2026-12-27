package com.pullkeeper.project.repository;

import com.pullkeeper.project.entity.TargetAccount;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TargetAccountRepository extends JpaRepository<TargetAccount, Long> {

	List<TargetAccount> findByTargetRoleIdInAndHiddenAtIsNullOrderById(Collection<Long> targetRoleIds);
}
