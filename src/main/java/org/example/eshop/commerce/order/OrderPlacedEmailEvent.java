package org.example.eshop.commerce.order;

import java.util.Map;

public record OrderPlacedEmailEvent(String recipient, String customerName, Map<String, Object> order) {}
