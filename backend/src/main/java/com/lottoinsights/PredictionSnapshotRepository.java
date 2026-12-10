package com.lottoinsights;

import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PredictionSnapshotRepository extends JpaRepository<PredictionSnapshot, Long> {
  Optional<PredictionSnapshot> findByGameTypeAndTargetDate(String gameType, LocalDate targetDate);
}
