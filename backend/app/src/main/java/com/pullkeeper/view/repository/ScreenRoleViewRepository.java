package com.pullkeeper.view.repository;

import com.pullkeeper.view.entity.ScreenRoleView;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ScreenRoleViewRepository extends JpaRepository<ScreenRoleView, Long> {

	List<ScreenRoleView> findByScreenIdInOrderByTargetRoleId(Collection<Long> screenIds);

	Optional<ScreenRoleView> findByScreenIdAndTargetRoleId(Long screenId, Long targetRoleId);
}
