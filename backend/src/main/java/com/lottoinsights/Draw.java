package com.lottoinsights;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalTime;

@Entity @Table(name="draws", uniqueConstraints=@UniqueConstraint(columnNames={"draw_date","game_type"}))
public class Draw {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
  @Column(name="draw_date", nullable=false) public LocalDate date;
  @Column(name="draw_time") public LocalTime drawTime;
  @Column(name="game_type", nullable=false) public String gameType;
  @Column(nullable=false) public String numbers;
  public Integer bonus;
  public String source;
  public String sourceUrl;
  public String predictionNumbers;
  public String matchedNumbers;
  public Integer matchCount;
  @Column(nullable=false) public boolean demo = false;
  public Draw() {}
}
