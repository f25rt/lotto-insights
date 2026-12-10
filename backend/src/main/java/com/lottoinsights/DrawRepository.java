package com.lottoinsights;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DrawRepository extends JpaRepository<Draw, Long> {
  List<Draw> findAllByOrderByDateDesc();
  List<Draw> findByGameTypeOrderByDateDesc(String gameType);
  boolean existsByDateAndGameType(LocalDate date, String gameType);
  java.util.Optional<Draw> findByDateAndGameType(LocalDate date, String gameType);
  java.util.Optional<Draw> findTopByGameTypeOrderByDateDesc(String gameType);
  long countByGameType(String gameType);
}
