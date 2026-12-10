package com.lottoinsights;

import jakarta.persistence.*;

@Entity @Table(name="app_settings")
public class Settings {
  @Id public Long id = 1L;
  public String provider = "Ollama (local)";
  public String apiBaseUrl = "http://ollama:11434/v1";
  public String model = "llama3.2";
  public String apiKey = "";
  public String sourceUrl = "https://www.pcso.gov.ph/searchlottoresult.aspx";
  public String gameType = "6/55 Grand Lotto";
  public String cron = "0 30 22 * * *";
  public String formula = "frequency*0.55 + recency*0.30 + balance*0.15";
  public double frequencyWeight = 0.55;
  public double recencyWeight = 0.30;
  public double balanceWeight = 0.15;
  public int historyWindow = 100;
  public Settings() {}
}
