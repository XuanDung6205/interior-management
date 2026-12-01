package org.example.eshop.commerce.integration;

import org.springframework.stereotype.Service;

/** Tells clients whether the app runs on a dev/test database, without exposing its name. */
@Service
public class CommerceRuntimeService {
    public record RuntimeInfo(String application, boolean isolatedData) {}

    private final DatabaseInfoRepository database;

    public CommerceRuntimeService(DatabaseInfoRepository database) {
        this.database = database;
    }

    public RuntimeInfo runtime() {
        String name = database.currentDatabaseName();
        boolean isolated = name != null && name.matches("furniture_shop_(dev|test_[a-z0-9_]+)");
        return new RuntimeInfo("nep-nha-commerce", isolated);
    }
}
