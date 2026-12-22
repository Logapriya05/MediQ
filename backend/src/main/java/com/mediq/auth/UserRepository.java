package com.mediq.auth;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    @Query("select u from User u where lower(u.email) = lower(:email)")
    Optional<User> findByEmailIgnoreCase(String email);

    @Query("select count(u) > 0 from User u where lower(u.email) = lower(:email)")
    boolean existsByEmailIgnoreCase(String email);

    @Query("select u.status from User u where u.id = :id")
    Optional<User.Status> findStatusById(Long id);

    /** Admin list. text must be lower case; an empty text matches everyone. */
    @Query("""
            select u from User u
            where (:role is null or u.role = :role)
              and (:status is null or u.status = :status)
              and (locate(:text, lower(u.fullName)) > 0 or locate(:text, lower(u.email)) > 0)
            order by u.id desc
            """)
    Page<User> search(Role role, User.Status status, String text, Pageable pageable);

    long countByRole(Role role);
}
