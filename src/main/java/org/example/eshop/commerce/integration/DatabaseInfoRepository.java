package org.example.eshop.commerce.integration;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class DatabaseInfoRepository {
    private final JdbcTemplate jdbc;

    public DatabaseInfoRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Name of the schema the application is connected to, or null if none is selected. */
    public String currentDatabaseName() {
        return jdbc.queryForObject("SELECT DATABASE()", String.class);
    }
}
