package com.pullkeeper.view.repository;

import com.pullkeeper.view.entity.EndpointSource;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EndpointSourceRepository extends JpaRepository<EndpointSource, EndpointSource.Key> {
}
