package vn.fpoly.coffee.model;

import java.util.List;

public record OrderRequest(String requestId, String channel, String tableToken, Integer tableId,
                           Integer slotId, Integer customerId, Integer staffId, String name,
                           String phone, int expectedTotal, List<OrderItem> items) {}
