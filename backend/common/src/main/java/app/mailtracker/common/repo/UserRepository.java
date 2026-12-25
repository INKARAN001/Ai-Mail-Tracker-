package app.mailtracker.common.repo;

import app.mailtracker.common.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByGoogleSubject(String googleSubject);

    Optional<User> findByEmail(String email);

    long countByDemoTrueAndCreatedAtAfter(Instant after);

    /** Bulk delete: the database cascades to mail accounts, emails, cards and deadlines. */
    @Modifying
    @Transactional
    @Query("delete from User u where u.demo = true and u.createdAt < :before")
    int deleteDemoUsersCreatedBefore(@Param("before") Instant before);
}
