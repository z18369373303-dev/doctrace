package com.sdmu.kb.user;

import com.sdmu.kb.auth.Role;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByLoginId(String loginId);

    Optional<User> findByStudentId(String studentId);

    boolean existsByLoginId(String loginId);

    boolean existsByStudentId(String studentId);

    List<User> findAllByOrderByIdAsc();

    long countByRole(Role role);
}
