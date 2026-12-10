package com.lottoinsights;

import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.client.RestClient;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@RestController @RequestMapping("/api") @CrossOrigin(origins="*")
public class LottoController {
  private static final String PCSO_RESULTS_URL="https://www.pcso.gov.ph/searchlottoresult.aspx";
  private static final String PCSO_RESULTS_FALLBACK_URL="https://lottomatik.pcso.gov.ph/lotto-results";
  private static final Logger log=LoggerFactory.getLogger(LottoController.class);
  private final DrawRepository draws;
  private final SettingsRepository settings;
  private final DatabaseConnectionManager database;
  private final ObjectMapper json;
  private final PredictionSnapshotRepository snapshots;
  public LottoController(DrawRepository d, SettingsRepository s, DatabaseConnectionManager db, ObjectMapper mapper, PredictionSnapshotRepository p) { draws=d; settings=s; database=db; json=mapper; snapshots=p; }

  @GetMapping("/database-status") public Map<String,Object> databaseStatus() { return database.status(); }

  @GetMapping("/draws") public List<Draw> all(@RequestParam(required=false) String game) {
    List<Draw> result=game == null || game.isBlank() ? draws.findAllByOrderByDateDesc() : draws.findByGameTypeOrderByDateDesc(game);
    boolean updated=false; for(Draw draw:result)if(draw.drawTime==null){draw.drawTime=LottoSchedule.DRAW_TIME;updated=true;}
    if(updated)draws.saveAll(result);
    return result;
  }
  @PostMapping("/draws") @ResponseStatus(HttpStatus.CREATED) public Draw add(@RequestBody Draw d) {
    validate(d); if(draws.existsByDateAndGameType(d.date,d.gameType)) throw new ResponseStatusException(HttpStatus.CONFLICT,"A draw for this date and game already exists.");
    if(d.drawTime==null)d.drawTime=LottoSchedule.DRAW_TIME;
    d.demo=false; if(d.source==null||d.source.isBlank())d.source="Manual entry"; saveWithPrediction(d); return d;
  }
  @DeleteMapping("/draws/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void delete(@PathVariable Long id) { draws.deleteById(id); }
  @GetMapping("/settings") public Settings getSettings() { return settings.findById(1L).orElseGet(()->settings.save(new Settings())); }
  @PutMapping("/settings") public Settings putSettings(@RequestBody Settings x) { x.id=1L; return settings.save(x); }

  @PostMapping("/import") public Map<String,Object> importSource() {
    return runImport();
  }
  public Map<String,Object> runImport() {
    int saved=0; boolean primaryRead=false; Exception primaryError=null;
    Map<String,LocalDate> latestSavedDates=latestSavedDates();
    LocalDate throughDate=LocalDate.now(ZoneId.of("Asia/Manila"));
    try {
      saved=importTableRows(fetchPage(PCSO_RESULTS_URL,"https://www.pcso.gov.ph/"),PCSO_RESULTS_URL,latestSavedDates,throughDate);
      primaryRead=true;
    } catch(Exception e) {
      primaryError=e;
      log.info("Primary PCSO results page unavailable; trying the PCSO LottoMatik results page: {}",e.toString());
    }
    if(saved==0) {
      try { saved=importFallbackResults(fetchPage(PCSO_RESULTS_FALLBACK_URL,"https://www.pcso.gov.ph/"),latestSavedDates,throughDate); }
      catch(Exception e) {
        log.warn("Could not import from PCSO results pages: primary={}, fallback={}",primaryError==null?"no new rows":primaryError.toString(),e.toString());
        if(!primaryRead) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Could not reach PCSO's official results pages right now. Try again shortly.");
      }
    }
    return Map.of("saved",saved,"message",saved==0?"No new draw dates after the saved results, through today, were found.":saved+" new forward-dated PCSO draw(s) imported.");
  }

  private Document fetchPage(String url,String referrer) throws Exception {
    return Jsoup.connect(url)
      .userAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
      .header("Accept","text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
      .header("Accept-Language","en-US,en;q=0.9")
      .referrer(referrer).timeout(30000).get();
  }

  private int importTableRows(Document doc,String sourceUrl,Map<String,LocalDate> latestSavedDates,LocalDate throughDate) {
    int saved=0;
    for(var row:doc.select("tr")) {
      var cells=row.select("td"); if(cells.size()<3) continue;
      String gameType=matchGame(cells.get(0).text()); if(gameType==null) continue;
      LocalDate date=parseDate(cells.get(2).text());
      List<Integer> numbers=parseCombination(cells.get(1).text(),maxNumber(gameType));
      if(getSettings().skipNonDrawDaySync&&!LottoSchedule.isDrawDay(gameType,LocalDate.now(ZoneId.of("Asia/Manila")))) continue;
      if(!isNewForwardDraw(gameType,date,latestSavedDates,throughDate)||numbers.size()!=6||draws.existsByDateAndGameType(date,gameType)) continue;
      Draw draw=new Draw(); draw.date=date; draw.gameType=gameType; draw.drawTime=LottoSchedule.DRAW_TIME; draw.numbers=numbers.toString().replace("[","").replace("]","");
      draw.source="PCSO official results"; draw.sourceUrl=sourceUrl; saveWithPrediction(draw); saved++;
    }
    return saved;
  }

  private int importFallbackResults(Document doc,Map<String,LocalDate> latestSavedDates,LocalDate throughDate) throws Exception {
    var payload=doc.selectFirst("script#__NEXT_DATA__");
    if(payload==null) throw new IllegalStateException("PCSO LottoMatik results data was not present.");
    JsonNode rows=json.readTree(payload.data()).findValue("latestResults");
    if(rows==null||!rows.isArray()) throw new IllegalStateException("PCSO LottoMatik results data could not be parsed.");
    int saved=0;
    for(JsonNode row:rows) {
      String gameType=mapFallbackGame(row.path("lottery").asText()); if(gameType==null) continue;
      LocalDate date; try { date=LocalDate.parse(row.path("drawDate").asText()); } catch(Exception ignored) { continue; }
      if(!isNewForwardDraw(gameType,date,latestSavedDates,throughDate)) continue;
      if(getSettings().skipNonDrawDaySync&&!LottoSchedule.isDrawDay(gameType,LocalDate.now(ZoneId.of("Asia/Manila")))) continue;
      JsonNode result=row.path("result"); if(!result.isArray()||result.size()!=6) continue;
      List<Integer> numbers=new ArrayList<>();
      for(JsonNode item:result) try { int n=Integer.parseInt(item.asText()); if(n<1||n>maxNumber(gameType)||numbers.contains(n)) { numbers.clear(); break; } numbers.add(n); } catch(Exception ignored) { numbers.clear(); break; }
      if(numbers.size()!=6||draws.existsByDateAndGameType(date,gameType)) continue;
      Draw draw=new Draw(); draw.date=date; draw.gameType=gameType; draw.drawTime=parseDrawTime(row.path("drawTime").asText()); draw.numbers=numbers.toString().replace("[","").replace("]","");
      if(draw.drawTime==null)draw.drawTime=LottoSchedule.DRAW_TIME;
      draw.source="PCSO LottoMatik results"; draw.sourceUrl=PCSO_RESULTS_FALLBACK_URL; saveWithPrediction(draw); saved++;
    }
    return saved;
  }

  private Map<String,LocalDate> latestSavedDates() {
    Map<String,LocalDate> latest=new HashMap<>();
    for(String game:LottoSchedule.games()) draws.findTopByGameTypeOrderByDateDesc(game).ifPresent(d->latest.put(game,d.date));
    return latest;
  }
  private boolean isNewForwardDraw(String game,LocalDate date,Map<String,LocalDate> latestSavedDates,LocalDate throughDate) {
    if(date==null||date.isAfter(throughDate)) return false;
    LocalDate latest=latestSavedDates.get(game);
    return latest==null||date.isAfter(latest);
  }

  private String mapFallbackGame(String code) {
    return switch(code) {
      case "UL58" -> "6/58 Ultra Lotto";
      case "GL55" -> "6/55 Grand Lotto";
      case "SL49" -> "6/49 Super Lotto";
      case "ML45" -> "6/45 Mega Lotto";
      case "LOTTO42" -> "6/42 Lotto";
      default -> null;
    };
  }
  @GetMapping("/prediction") public Map<String,Object> prediction(@RequestParam(defaultValue="6/55 Grand Lotto") String game) {
    List<Draw> history=draws.findByGameTypeOrderByDateDesc(game); Settings cfg=getSettings(); int window=Math.min(Math.max(1,cfg.historyWindow),history.size());
    int max=maxNumber(game);
    if(history.isEmpty()) { LocalDate target=nextDrawDate(game); Map<String,Object> empty=new HashMap<>(); empty.put("gameType",game); empty.put("numbers",List.of()); empty.put("rankings",List.of()); empty.put("drawCount",0); empty.put("window",0); empty.put("range",max); empty.put("formula",cfg.formula); empty.put("disclaimer","No historical draws are saved for this lotto type yet."); empty.put("nextDrawDate",target.toString()); empty.put("nextDrawTime",LottoSchedule.DRAW_TIME.toString()); empty.put("matchCount",0); empty.put("matchedNumbers",List.of()); return empty; }
    double[] counts=new double[max+1], recent=new double[max+1];
    for(int i=0;i<window;i++){ String[] parts=history.get(i).numbers.split(","); for(String p:parts)try{int n=Integer.parseInt(p.trim());if(n>=1&&n<=max){counts[n]++;recent[n]+=Math.max(1,window-i);}}catch(Exception ignored){} }
    double maxFrequency=Arrays.stream(counts).max().orElse(1), maxRecent=Arrays.stream(recent).max().orElse(1);
    double weightTotal=Math.max(.0001,cfg.frequencyWeight+cfg.recencyWeight+cfg.balanceWeight);
    List<Map<String,Object>> ranked=new ArrayList<>();
    for(int n=1;n<=max;n++) {
      double midpoint=(max+1.0)/2.0;
      double balance=1.0-Math.abs(n-midpoint)/midpoint;
      double score=(cfg.frequencyWeight*counts[n]/Math.max(1,maxFrequency)+cfg.recencyWeight*recent[n]/Math.max(1,maxRecent)+cfg.balanceWeight*balance)/weightTotal;
      ranked.add(Map.of("number",n,"frequency",(int)counts[n],"score",Math.round(score*10000.0)/100.0));
    }
    ranked.sort((a,b)->Double.compare((double)b.get("score"),(double)a.get("score")));
    List<Integer> picks=ranked.stream().limit(6).map(x->(Integer)x.get("number")).sorted().toList();
    LocalDate target=nextDrawDate(game);
    PredictionSnapshot snapshot=snapshots.findByGameTypeAndTargetDate(game,target).orElse(null);
    if(snapshot==null) { snapshot=new PredictionSnapshot(); snapshot.gameType=game; snapshot.targetDate=target; snapshot.targetTime=LottoSchedule.DRAW_TIME; snapshot.numbers=picks.toString().replace("[","").replace("]",""); snapshot=snapshots.save(snapshot); PredictionSnapshot saved=snapshot; draws.findByDateAndGameType(target,game).ifPresent(d->{applyMatch(d,saved);draws.save(d);}); }
    List<Integer> savedPicks=parseNumbers(snapshot.numbers);
    Draw outcome=draws.findByDateAndGameType(target,game).orElse(null);
    List<Integer> matched=outcome==null?List.of():parseNumbers(outcome.matchedNumbers);
    Map<String,Object> response=new HashMap<>(); response.put("gameType",game); response.put("numbers",savedPicks); response.put("rankings",ranked); response.put("drawCount",history.size()); response.put("window",window); response.put("range",max); response.put("formula",cfg.formula); response.put("disclaimer","This saved set is an historical ranking, not an increase in the chance of winning. Each combination has equal odds in a fair draw."); response.put("nextDrawDate",target.toString()); response.put("nextDrawTime",snapshot.targetTime==null?LottoSchedule.DRAW_TIME.toString():snapshot.targetTime.toString()); response.put("matchCount",matched.size()); response.put("matchedNumbers",matched);
    return response;
  }

  @GetMapping("/predictions") public List<Map<String,Object>> predictionsByGame() {
    return LottoSchedule.games().stream().map(this::prediction).toList();
  }

  @PostMapping("/predictions/snapshot") public Map<String,Object> saveDailySnapshots() {
    int created=0; for(String game:LottoSchedule.games()) if(createSnapshot(game))created++;
    return Map.of("created",created,"message",created+" next-draw prediction(s) saved.");
  }
  public void createDailySnapshots() { for(String game:LottoSchedule.games())createSnapshot(game); }
  private boolean createSnapshot(String game) {
    if(draws.findByGameTypeOrderByDateDesc(game).isEmpty())return false;
    LocalDate target=nextDrawDate(game); if(snapshots.findByGameTypeAndTargetDate(game,target).isPresent())return false;
    prediction(game); return true;
  }
  private LocalDate nextDrawDate(String game) {
    LocalDate today=LocalDate.now(ZoneId.of("Asia/Manila"));
    boolean includeToday=LocalTime.now(ZoneId.of("Asia/Manila")).isBefore(LottoSchedule.DRAW_TIME)&&!draws.existsByDateAndGameType(today,game);
    return LottoSchedule.next(game,today,includeToday);
  }
  private void saveWithPrediction(Draw draw) { snapshots.findByGameTypeAndTargetDate(draw.gameType,draw.date).ifPresent(s->applyMatch(draw,s)); draws.save(draw); }
  private void applyMatch(Draw draw,PredictionSnapshot snapshot) {
    Set<Integer> actual=new HashSet<>(parseNumbers(draw.numbers)); List<Integer> matched=parseNumbers(snapshot.numbers).stream().filter(actual::contains).toList();
    draw.predictionNumbers=snapshot.numbers; draw.matchedNumbers=matched.toString().replace("[","").replace("]",""); draw.matchCount=matched.size();
  }
  private List<Integer> parseNumbers(String value) { if(value==null||value.isBlank())return List.of(); List<Integer> result=new ArrayList<>(); for(String p:value.split(","))try{result.add(Integer.parseInt(p.trim()));}catch(Exception ignored){} return result; }
  private LocalTime parseDrawTime(String text) { try{return OffsetTime.parse(text).withOffsetSameInstant(ZoneOffset.ofHours(8)).toLocalTime();}catch(Exception ignored){} try{return LocalTime.parse(text);}catch(Exception ignored){return null;} }
  @PostMapping("/insight") public Map<String,String> insight(@RequestBody Map<String,String> body) {
    Settings cfg=getSettings(); boolean localOllama=cfg.provider!=null&&cfg.provider.toLowerCase(Locale.ROOT).contains("ollama");
    if(!localOllama&&(cfg.apiKey==null || cfg.apiKey.isBlank())) return Map.of("insight","Add an API key in Settings for this hosted AI provider. Local Ollama does not need a key.");
    try {
      String stats=body.getOrDefault("stats","No statistics provided.");
      String base=(cfg.apiBaseUrl==null?"https://api.openai.com/v1":cfg.apiBaseUrl).replaceAll("/$","");
      Map<String,Object> request=Map.of("model",cfg.model==null?"gpt-4o-mini":cfg.model,"temperature",0.0,"messages",List.of(
        Map.of("role","system","content","Restate the supplied statistics in one concise sentence. Use only the same facts and exact numbers from the input; do not add interpretations or invent counts, percentages, rankings, or number values. If the input lacks detail, say so. Never imply predictive certainty, recommend spending, or say a number is more likely in a fair independent draw."),
        Map.of("role","user","content",stats)));
      RestClient.Builder client=RestClient.builder().baseUrl(base);
      if(cfg.apiKey!=null&&!cfg.apiKey.isBlank()) client.defaultHeader("Authorization","Bearer "+cfg.apiKey);
      Map<?,?> response=client.build().post().uri("/chat/completions").contentType(MediaType.APPLICATION_JSON).body(request).retrieve().body(Map.class);
      List<?> choices=(List<?>)response.get("choices"); Map<?,?> choice=(Map<?,?>)choices.get(0); Map<?,?> message=(Map<?,?>)choice.get("message"); String reply=String.valueOf(message.get("content"));
      var suppliedNumbers=java.util.regex.Pattern.compile("\\d+(?:\\.\\d+)?%?").matcher(stats);
      while(suppliedNumbers.find()) if(!reply.contains(suppliedNumbers.group())) return Map.of("insight","Historical statistics: "+stats);
      var numbers=java.util.regex.Pattern.compile("\\d+(?:\\.\\d+)?%?").matcher(reply);
      while(numbers.find()) if(!stats.contains(numbers.group())) return Map.of("insight","Historical statistics: "+stats);
      return Map.of("insight",reply);
    } catch(Exception ex) { return Map.of("insight","AI summary unavailable. The historical frequency ranking is still available."); }
  }
  private void validate(Draw d) {
    if(d.date==null || d.gameType==null || d.gameType.isBlank() || d.numbers==null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Date, game type, and six numbers are required.");
    int max=maxNumber(d.gameType);
    List<Integer> nums=extractSix(List.of(d.numbers)); if(nums.size()!=6 || nums.stream().anyMatch(n->n<1||n>max)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enter exactly six unique numbers from 1 to "+max+" for this lotto type.");
    d.numbers=nums.toString().replace("[","").replace("]","");
  }
  private List<Integer> extractSix(List<String> values) {
    List<Integer> out=new ArrayList<>(); for(String v:values) { var m=java.util.regex.Pattern.compile("(?<!\\d)0?([1-9]|[1-5][0-9])(?!\\d)").matcher(v); while(m.find()) {int n=Integer.parseInt(m.group(1)); if(!out.contains(n))out.add(n);} } return out.size()==6?out:List.of();
  }
  private boolean sameGame(String source, String selected) {
    String sourceDigits=source.replaceAll("\\D","");
    String selectedDigits=selected.replaceAll("\\D","");
    return !selectedDigits.isBlank() && sourceDigits.contains(selectedDigits);
  }
  private String matchGame(String source) {
    for(String game:List.of("6/58 Ultra Lotto","6/55 Grand Lotto","6/49 Super Lotto","6/45 Mega Lotto","6/42 Lotto"))
      if(sameGame(source,game)) return game;
    return null;
  }
  private List<Integer> parseCombination(String text, int max) {
    List<Integer> out=new ArrayList<>();
    var m=java.util.regex.Pattern.compile("(?<!\\d)(\\d{1,2})(?!\\d)").matcher(text);
    while(m.find()) { int n=Integer.parseInt(m.group(1)); if(n>=1&&n<=max&&!out.contains(n)) out.add(n); }
    return out.size()==6?out:List.of();
  }
  private int maxNumber(String game) {
    var m=java.util.regex.Pattern.compile("6\\s*/\\s*(\\d+)").matcher(game==null?"":game);
    if(m.find())try{return Integer.parseInt(m.group(1));}catch(NumberFormatException ignored){}
    return 55;
  }
  private LocalDate parseDate(String text) {
    var m=java.util.regex.Pattern.compile("(\\d{4})[-/](\\d{1,2})[-/](\\d{1,2})").matcher(text); if(m.find())try{return LocalDate.of(Integer.parseInt(m.group(1)),Integer.parseInt(m.group(2)),Integer.parseInt(m.group(3)));}catch(Exception ignored){}
    m=java.util.regex.Pattern.compile("(\\d{1,2})/(\\d{1,2})/(\\d{4})").matcher(text); if(m.find())try{return LocalDate.of(Integer.parseInt(m.group(3)),Integer.parseInt(m.group(1)),Integer.parseInt(m.group(2)));}catch(Exception ignored){}
    return null;
  }
}
