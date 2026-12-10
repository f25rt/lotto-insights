package com.lottoinsights;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController @RequestMapping("/api")
public class DatabaseConfigController {
  private final DatabaseConnectionManager database;
  public DatabaseConfigController(DatabaseConnectionManager database) { this.database=database; }
  @GetMapping("/database-config") public Map<String,Object> get() { return database.configuration(); }
  @PostMapping("/database-config") public Map<String,String> update(@RequestBody DatabaseConfigRequest request,
      @RequestHeader(name="X-Admin-Token",required=false) String token) {
    if(!database.hasValidAdminToken(token)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Enter the database admin key configured for this deployment.");
    try { database.update(request); return Map.of("message","Database connection updated and checked."); }
    catch(IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST,e.getMessage()); }
    catch(IllegalStateException e) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,e.getMessage()); }
  }
}
