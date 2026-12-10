package com.lottoinsights;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.Trigger;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class LottoImportScheduler implements SchedulingConfigurer {
  private static final Logger log = LoggerFactory.getLogger(LottoImportScheduler.class);
  private final LottoController controller;
  private final SettingsRepository settings;
  public LottoImportScheduler(LottoController controller, SettingsRepository settings) { this.controller=controller; this.settings=settings; }
  @Override public void configureTasks(ScheduledTaskRegistrar registrar) {
    registrar.addTriggerTask(() -> {
      try { controller.runImport(); }
      catch(Exception e) { log.warn("Scheduled lottery result import failed: {}", e.getMessage()); }
    }, (Trigger) context -> {
      String expression=settings.findById(1L).map(s->s.cron).filter(s->s!=null&&!s.isBlank()).orElse("0 0 9 * * *");
      try { return new CronTrigger(expression, java.util.TimeZone.getTimeZone("Asia/Manila")).nextExecution(context); }
      catch(IllegalArgumentException e) { log.warn("Invalid draw import schedule; using daily at 22:30 Manila time"); return new CronTrigger("0 30 22 * * *", java.util.TimeZone.getTimeZone("Asia/Manila")).nextExecution(context); }
    });
  }
  @Scheduled(cron="0 5 0 * * *", zone="Asia/Manila")
  public void saveNextDrawPredictions() {
    try { controller.createDailySnapshots(); }
    catch(Exception e) { log.warn("Could not save next-draw predictions: {}", e.getMessage()); }
  }
}
