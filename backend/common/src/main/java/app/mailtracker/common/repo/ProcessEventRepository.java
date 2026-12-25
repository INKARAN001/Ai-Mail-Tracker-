package app.mailtracker.common.repo;

import app.mailtracker.common.domain.ProcessEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ProcessEventRepository extends JpaRepository<ProcessEvent, UUID> {

    List<ProcessEvent> findByProcessIdOrderByCreatedAtAsc(UUID processId);
}
