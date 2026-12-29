package com.pullkeeper.view.repository;

import com.pullkeeper.view.entity.EndpointRoleAccess;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EndpointRoleAccessRepository extends JpaRepository<EndpointRoleAccess, EndpointRoleAccess.Key> {

	List<EndpointRoleAccess> findByEndpointIdIn(Collection<Long> endpointIds);
}
