package com.pullkeeper.view.repository;

import com.pullkeeper.view.entity.ResourceOwner;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ResourceOwnerRepository extends JpaRepository<ResourceOwner, Long> {
}
