package com.kiit.dating.repository;

import com.kiit.dating.entity.PushSubscription;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PushSubscriptionRepository extends JpaRepository<PushSubscription, Long> {

    List<PushSubscription> findByUserId(Long userId);

    Optional<PushSubscription> findByUserIdAndEndpoint(Long userId, String endpoint);

    @Modifying
    @Query("DELETE FROM PushSubscription p WHERE p.user.id = :userId AND p.endpoint = :endpoint")
    void deleteByUserIdAndEndpoint(@Param("userId") Long userId, @Param("endpoint") String endpoint);

    @Modifying
    @Query("DELETE FROM PushSubscription p WHERE p.user.id = :userId")
    void deleteAllByUserId(@Param("userId") Long userId);
}
