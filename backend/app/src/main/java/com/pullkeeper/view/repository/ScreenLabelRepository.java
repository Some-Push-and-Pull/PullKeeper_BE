package com.pullkeeper.view.repository;

import com.pullkeeper.view.entity.ScreenLabel;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ScreenLabelRepository extends JpaRepository<ScreenLabel, Long> {

	List<ScreenLabel> findByProjectId(Long projectId);

	Optional<ScreenLabel> findByProjectIdAndRouteTemplate(Long projectId, String routeTemplate);

	Optional<ScreenLabel> findByProjectIdAndName(Long projectId, String name);
}
