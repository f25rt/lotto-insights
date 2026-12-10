package com.lottoinsights;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

@Component
public class DatabaseConnectionManager {
  private static final Logger log=LoggerFactory.getLogger(DatabaseConnectionManager.class);
  private final SwitchableDataSource dataSource;
  private final String bootstrapUrl, bootstrapUsername, bootstrapPassword, encryptionKey, adminToken;
  private String activeProvider, activeUrl, activeUsername, activePassword;

  public DatabaseConnectionManager(SwitchableDataSource ds,
      @Value("${spring.datasource.url}") String url,
      @Value("${spring.datasource.username}") String username,
      @Value("${spring.datasource.password}") String password,
      @Value("${APP_DB_CREDENTIALS_KEY:}") String encryptionKey,
      @Value("${APP_DB_ADMIN_TOKEN:}") String adminToken,
      @Value("${APP_DB_PROVIDER:PostgreSQL}") String provider) {
    dataSource=ds; bootstrapUrl=url; bootstrapUsername=username; bootstrapPassword=password;
    this.encryptionKey=encryptionKey; this.adminToken=adminToken;
    activeProvider=provider; activeUrl=url; activeUsername=username; activePassword=password;
  }

  @EventListener(ApplicationReadyEvent.class)
  public void restoreSavedConfiguration() {
    try(Connection bootstrap=connect(bootstrapUrl,bootstrapUsername,bootstrapPassword); Statement st=bootstrap.createStatement()) {
      st.execute("CREATE TABLE IF NOT EXISTS lotto_database_config (id integer primary key, provider varchar(80) not null, jdbc_url text not null, db_username varchar(255) not null, encrypted_password text not null)");
      try(ResultSet rs=st.executeQuery("SELECT provider,jdbc_url,db_username,encrypted_password FROM lotto_database_config WHERE id=1")) {
        if(rs.next()) activate(rs.getString(1),rs.getString(2),rs.getString(3),decrypt(rs.getString(4)));
      }
    } catch(Exception e) { log.info("No saved database connection override was restored: {}",e.getMessage()); }
  }

  public synchronized Map<String,Object> status() {
    boolean connected=false;
    try(Connection c=dataSource.getConnection()) { connected=c.isValid(3); } catch(Exception ignored) {}
    return Map.of("provider",activeProvider,"host",hostOf(activeUrl),"database",databaseOf(activeUrl),"connected",connected,"credentialsManagedBy","Settings page (encrypted at rest)");
  }

  public synchronized Map<String,Object> configuration() {
    Map<String,Object> out=new LinkedHashMap<>();
    out.put("provider",activeProvider); out.put("url",activeUrl); out.put("username",activeUsername);
    out.put("passwordConfigured",activePassword!=null&&!activePassword.isBlank());
    return out;
  }

  public synchronized void update(DatabaseConfigRequest request) {
    requireAdminToken(); requireEncryptionKey();
    if(request==null || request.url()==null || !request.url().startsWith("jdbc:postgresql://")) throw new IllegalArgumentException("Enter a PostgreSQL JDBC URL.");
    if(request.username()==null || request.username().isBlank()) throw new IllegalArgumentException("Enter the database username.");
    String provider=request.provider();
    if(!"Local PostgreSQL".equals(provider) && !"Supabase".equals(provider)) throw new IllegalArgumentException("Choose Supabase or Local PostgreSQL.");
    String url=request.url().trim();
    String lowerUrl=url.toLowerCase(Locale.ROOT);
    String authority=lowerUrl.substring("jdbc:postgresql://".length()).split("[/?,]",2)[0];
    if(authority.contains("@") || lowerUrl.matches(".*[?&](user|password)=.*")) throw new IllegalArgumentException("Keep usernames and passwords in their separate fields, not in the connection URL.");
    if("Supabase".equals(provider) && !url.toLowerCase(Locale.ROOT).contains("sslmode=")) url += url.contains("?")?"&sslmode=require":"?sslmode=require";
    String password=request.password()==null?"":request.password();
    if(password.isBlank()) {
      if(url.equals(activeUrl)&&request.username().equals(activeUsername)) password=activePassword;
      else if(url.equals(bootstrapUrl)&&request.username().equals(bootstrapUsername)) password=bootstrapPassword;
    }
    if(password==null||password.isBlank()) throw new IllegalArgumentException("Enter the database password. Leave it blank only to keep the current connection password.");
    activate(provider,url,request.username().trim(),password);
    saveBootstrap(provider,url,request.username().trim(),encrypt(password));
  }

  private void activate(String provider,String url,String username,String password) {
    HikariConfig cfg=new HikariConfig(); cfg.setJdbcUrl(url); cfg.setUsername(username); cfg.setPassword(password); cfg.setMaximumPoolSize(5); cfg.setConnectionTimeout(8000); cfg.setPoolName("lotto-active-database");
    HikariDataSource next=new HikariDataSource(cfg);
    try(Connection c=next.getConnection()) { ensureSchema(c); }
    catch(Exception e) { next.close(); throw new IllegalArgumentException("Could not connect to that database. Check the host, database name, username, password, and SSL setting.",e); }
    dataSource.switchTo(next); activeProvider=provider; activeUrl=url; activeUsername=username; activePassword=password;
  }

  private void ensureSchema(Connection c) throws Exception {
    try(Statement st=c.createStatement()) {
      st.execute("CREATE TABLE IF NOT EXISTS draws (id bigserial primary key, draw_date date not null, game_type varchar(255) not null, numbers varchar(255) not null, bonus integer, source varchar(255), source_url varchar(500), demo boolean not null default false)");
      st.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_draws_draw_date_game_type ON draws(draw_date,game_type)");
      st.execute("CREATE TABLE IF NOT EXISTS app_settings (id bigint primary key, provider varchar(255), api_base_url varchar(500), model varchar(255), api_key varchar(2000), source_url varchar(500), game_type varchar(255), cron varchar(255), formula varchar(1000), frequency_weight double precision not null default 0.55, recency_weight double precision not null default 0.30, balance_weight double precision not null default 0.15, history_window integer not null default 100)");
    }
  }

  private void saveBootstrap(String provider,String url,String username,String passwordCipher) {
    try(Connection c=connect(bootstrapUrl,bootstrapUsername,bootstrapPassword); Statement st=c.createStatement()) {
      st.execute("CREATE TABLE IF NOT EXISTS lotto_database_config (id integer primary key, provider varchar(80) not null, jdbc_url text not null, db_username varchar(255) not null, encrypted_password text not null)");
      try(PreparedStatement ps=c.prepareStatement("INSERT INTO lotto_database_config(id,provider,jdbc_url,db_username,encrypted_password) VALUES(1,?,?,?,?) ON CONFLICT(id) DO UPDATE SET provider=EXCLUDED.provider,jdbc_url=EXCLUDED.jdbc_url,db_username=EXCLUDED.db_username,encrypted_password=EXCLUDED.encrypted_password")) {
        ps.setString(1,provider); ps.setString(2,url); ps.setString(3,username); ps.setString(4,passwordCipher); ps.executeUpdate();
      }
    } catch(Exception e) { throw new IllegalStateException("The new database is active, but its startup configuration could not be saved to the deployment database.",e); }
  }

  private Connection connect(String url,String user,String password) throws Exception {
    return DriverManager.getConnection(url,user,password);
  }
  private void requireAdminToken() {
    if(adminToken.isBlank()) throw new IllegalStateException("Database changes are disabled until APP_DB_ADMIN_TOKEN is configured.");
  }
  public boolean hasValidAdminToken(String token) {
    return !adminToken.isBlank() && token!=null && MessageDigest.isEqual(adminToken.getBytes(StandardCharsets.UTF_8),token.getBytes(StandardCharsets.UTF_8));
  }
  private void requireEncryptionKey() { if(encryptionKey.isBlank()) throw new IllegalStateException("Database changes are disabled until APP_DB_CREDENTIALS_KEY is configured."); }
  private String encrypt(String plain) {
    try { byte[] iv=new byte[12]; new SecureRandom().nextBytes(iv); Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE,key(),new GCMParameterSpec(128,iv)); byte[] encrypted=cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8)); return Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length+encrypted.length).put(iv).put(encrypted).array()); }
    catch(Exception e) { throw new IllegalStateException("Could not protect the database password.",e); }
  }
  private String decrypt(String value) {
    requireEncryptionKey();
    try { byte[] packed=Base64.getDecoder().decode(value); byte[] iv=java.util.Arrays.copyOfRange(packed,0,12); byte[] encrypted=java.util.Arrays.copyOfRange(packed,12,packed.length); Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,iv)); return new String(cipher.doFinal(encrypted),StandardCharsets.UTF_8); }
    catch(Exception e) { throw new IllegalStateException("Saved database credentials could not be decrypted. Check APP_DB_CREDENTIALS_KEY.",e); }
  }
  private SecretKeySpec key() throws Exception { return new SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(encryptionKey.getBytes(StandardCharsets.UTF_8)),"AES"); }
  private String hostOf(String url) { var m=java.util.regex.Pattern.compile("jdbc:postgresql://([^/:?]+)").matcher(url); return m.find()?m.group(1):"Not available"; }
  private String databaseOf(String url) { var m=java.util.regex.Pattern.compile("jdbc:postgresql://[^/:?]+(?::\\d+)?/([^?;]+)").matcher(url); return m.find()?m.group(1):"Not available"; }
}
