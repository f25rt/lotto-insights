package com.lottoinsights;

import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.client.RestClient;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.http.MediaType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@RestController @RequestMapping("/api") @CrossOrigin(origins="*")
public class LottoController {
  private static final Logger log=LoggerFactory.getLogger(LottoController.class);
  private final DrawRepository draws;
  private final SettingsRepository settings;
  private final DatabaseConnectionManager database;
  public LottoController(DrawRepository d, SettingsRepository s, DatabaseConnectionManager db) { draws=d; settings=s; database=db; }

  @GetMapping("/database-status") public Map<String,Object> databaseStatus() { return database.status(); }

  @GetMapping("/draws") public List<Draw> all(@RequestParam(required=false) String game) {
    return game == null || game.isBlank() ? draws.findAllByOrderByDateDesc() : draws.findByGameTypeOrderByDateDesc(game);
  }
  @PostMapping("/draws") @ResponseStatus(HttpStatus.CREATED) public Draw add(@RequestBody Draw d) {
    validate(d); if(draws.existsByDateAndGameType(d.date,d.gameType)) throw new ResponseStatusException(HttpStatus.CONFLICT,"A draw for this date and game already exists.");
    d.demo=false; if(d.source==null||d.source.isBlank())d.source="Manual entry"; return draws.save(d);
  }
  @DeleteMapping("/draws/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void delete(@PathVariable Long id) { draws.deleteById(id); }
  @GetMapping("/settings") public Settings getSettings() { return settings.findById(1L).orElseGet(()->settings.save(new Settings())); }
  @PutMapping("/settings") public Settings putSettings(@RequestBody Settings x) { x.id=1L; return settings.save(x); }

  @PostMapping("/import") public Map<String,Object> importSource() {
    return runImport();
  }
  public Map<String,Object> runImport() {
    Settings cfg=getSettings(); if(cfg.sourceUrl==null || !cfg.sourceUrl.startsWith("https://")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Add a secure source URL in Settings first.");
    try {
      Document doc=Jsoup.connect(cfg.sourceUrl).userAgent("Mozilla/5.0 (compatible; LottoInsights/1.0)").timeout(20000).get(); int saved=0;
      for(var row:doc.select("tr")) {
        var cells=row.select("td");
        if(cells.size()<3) continue;
        String gameType=matchGame(cells.get(0).text());
        if(gameType==null) continue;
        LocalDate date=parseDate(cells.get(2).text());
        List<Integer> nums=parseCombination(cells.get(1).text(),maxNumber(gameType));
        if(date==null || nums.size()!=6 || draws.existsByDateAndGameType(date,gameType)) continue;
        Draw d=new Draw(); d.date=date; d.gameType=gameType; d.numbers=nums.toString().replace("[","").replace("]",""); d.source="PCSO web import"; d.sourceUrl=cfg.sourceUrl; draws.save(d); saved++;
      }
      return Map.of("saved",saved,"message",saved==0?"No new matching results were found. The source may not have posted today's draw yet.":saved+" draw(s) imported.");
    } catch(Exception e) { log.warn("Could not import draw results from {}: {}",cfg.sourceUrl,e.toString()); throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Could not read that source. Expected a results table with game, six-number combination, and date columns."); }
  }
  @GetMapping("/prediction") public Map<String,Object> prediction(@RequestParam(defaultValue="6/55 Grand Lotto") String game) {
    List<Draw> history=draws.findByGameTypeOrderByDateDesc(game); Settings cfg=getSettings(); int window=Math.min(Math.max(1,cfg.historyWindow),history.size());
    int max=maxNumber(game);
    if(history.isEmpty()) return Map.of("gameType",game,"numbers",List.of(),"rankings",List.of(),"drawCount",0,"window",0,"range",max,"formula",cfg.formula,"disclaimer","No historical draws are saved for this lotto type yet.");
    double[] counts=new double[56], recent=new double[56];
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
    return Map.of("gameType",game,"numbers",picks,"rankings",ranked,"drawCount",history.size(),"window",window,"range",max,"formula",cfg.formula,"disclaimer","Historical frequencies describe past draws; each combination has the same chance in a fair draw.");
  }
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
    List<Integer> out=new ArrayList<>(); for(String v:values) { var m=java.util.regex.Pattern.compile("(?<!\\d)0?([1-9]|[1-4][0-9]|5[0-5])(?!\\d)").matcher(v); while(m.find()) {int n=Integer.parseInt(m.group(1)); if(!out.contains(n))out.add(n);} } return out.size()==6?out:List.of();
  }
  private boolean sameGame(String source, String selected) {
    String sourceDigits=source.replaceAll("\\D","");
    String selectedDigits=selected.replaceAll("\\D","");
    return !selectedDigits.isBlank() && sourceDigits.contains(selectedDigits);
  }
  private String matchGame(String source) {
    for(String game:List.of("6/55 Grand Lotto","6/49 Super Lotto","6/45 Mega Lotto","6/42 Lotto"))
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
