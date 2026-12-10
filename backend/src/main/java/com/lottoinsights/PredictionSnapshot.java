package com.lottoinsights;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;

@Entity
@Table(name="prediction_snapshots", uniqueConstraints=@UniqueConstraint(columnNames={"game_type", "target_date"}))
public class PredictionSnapshot {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
  @Column(name="game_type", nullable=false) public String gameType;
  @Column(name="target_date", nullable=false) public LocalDate targetDate;
  @Column(name="target_time") public LocalTime targetTime;
  @Column(nullable=false) public String numbers;
  @Column(nullable=false) public OffsetDateTime createdAt=OffsetDateTime.now();
  public PredictionSnapshot() {}
}
