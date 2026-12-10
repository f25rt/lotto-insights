package com.lottoinsights;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.AbstractDataSource;
import com.zaxxer.hikari.HikariDataSource;

public class SwitchableDataSource extends AbstractDataSource {
  private final AtomicReference<HikariDataSource> current;
  public SwitchableDataSource(HikariDataSource initial) { current = new AtomicReference<>(initial); }
  public HikariDataSource currentPool() { return current.get(); }
  public void switchTo(HikariDataSource next) {
    HikariDataSource previous=current.getAndSet(next);
    if(previous!=null && previous!=next) previous.close();
  }
  @Override public Connection getConnection() throws SQLException { return current.get().getConnection(); }
  @Override public Connection getConnection(String username, String password) throws SQLException { return current.get().getConnection(username,password); }
  public DataSource asDataSource() { return this; }
}
