package app.mailtracker.common.repo;

import app.mailtracker.common.domain.TrackedProcess;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TrackedProcessRepository extends JpaRepository<TrackedProcess, UUID> {

    Optional<TrackedProcess> findByIdAndUserId(UUID id, UUID userId);

    Optional<TrackedProcess> findByUserIdAndTypeAndCompanyKey(UUID userId, TrackedProcess.Type type, String companyKey);

    List<TrackedProcess> findByUserIdAndTypeAndCompanyDomain(UUID userId, TrackedProcess.Type type, String companyDomain);

    List<TrackedProcess> findByUserIdAndTypeOrderByLastActivityAtDesc(UUID userId, TrackedProcess.Type type);
}
