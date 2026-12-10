package com.lottoinsights;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity @Table(name="draws", uniqueConstraints=@UniqueConstraint(columnNames={"draw_date","game_type"}))
public class Draw {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
  @Column(name="draw_date", nullable=false) public LocalDate date;
  @Column(name="game_type", nullable=false) public String gameType;
  @Column(nullable=false) public String numbers;
  public Integer bonus;
  public String source;
  public String sourceUrl;
  @Column(nullable=false) public boolean demo = false;
  public Draw() {}
}
