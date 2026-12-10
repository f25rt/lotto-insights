package com.lottoinsights;

import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import com.zaxxer.hikari.HikariDataSource;

@Configuration
public class DatabaseDataSourceConfiguration {
  @Bean @Primary
  SwitchableDataSource dataSource(DataSourceProperties properties) {
    HikariDataSource initial=properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
    return new SwitchableDataSource(initial);
  }
}
