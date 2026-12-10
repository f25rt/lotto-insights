package com.lottoinsights;

import java.time.*;
import java.util.List;
import java.util.Set;

public final class LottoSchedule {
  public static final LocalTime DRAW_TIME=LocalTime.of(21,0);
  private LottoSchedule() {}
  public static Set<DayOfWeek> days(String game) {
    if (game.contains("6/58")) return Set.of(DayOfWeek.TUESDAY,DayOfWeek.FRIDAY,DayOfWeek.SUNDAY);
    if (game.contains("6/55")) return Set.of(DayOfWeek.MONDAY,DayOfWeek.WEDNESDAY,DayOfWeek.SATURDAY);
    if (game.contains("6/49")) return Set.of(DayOfWeek.TUESDAY,DayOfWeek.THURSDAY,DayOfWeek.SUNDAY);
    if (game.contains("6/45")) return Set.of(DayOfWeek.MONDAY,DayOfWeek.WEDNESDAY,DayOfWeek.FRIDAY);
    if (game.contains("6/42")) return Set.of(DayOfWeek.TUESDAY,DayOfWeek.THURSDAY,DayOfWeek.SATURDAY);
    return Set.of();
  }
  public static LocalDate next(String game, LocalDate from, boolean includeToday) {
    LocalDate date=from;
    for(int i=0;i<8;i++,date=date.plusDays(1))
      if((includeToday||!date.equals(from))&&days(game).contains(date.getDayOfWeek())) return date;
    return from.plusDays(7);
  }
  public static boolean isDrawDay(String game, LocalDate date) { return days(game).contains(date.getDayOfWeek()); }
  public static List<String> games() { return List.of("6/58 Ultra Lotto","6/55 Grand Lotto","6/49 Super Lotto","6/45 Mega Lotto","6/42 Lotto"); }
}
