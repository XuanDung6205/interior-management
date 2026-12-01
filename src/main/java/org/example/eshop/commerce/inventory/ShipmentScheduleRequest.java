package org.example.eshop.commerce.inventory;

public record ShipmentScheduleRequest(String kind, String scheduledFrom, String scheduledTo,
        String installationAt, Long installerUserId) {
    public ShipmentScheduleRequest(String kind, String scheduledFrom, String scheduledTo, String installationAt) {
        this(kind, scheduledFrom, scheduledTo, installationAt, null);
    }
}
