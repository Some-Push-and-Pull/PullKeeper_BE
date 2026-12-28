package com.pullkeeper.view.repository;

import com.pullkeeper.view.entity.EndpointRoleAccess;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EndpointRoleAccessRepository extends JpaRepository<EndpointRoleAccess, EndpointRoleAccess.Key> {
}
