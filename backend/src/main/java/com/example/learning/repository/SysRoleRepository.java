package com.example.learning.repository;

import com.example.learning.entity.SysRoleEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SysRoleRepository extends JpaRepository<SysRoleEntity, Long> {

    Optional<SysRoleEntity> findByCode(String code);
}
