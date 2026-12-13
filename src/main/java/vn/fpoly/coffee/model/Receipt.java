package vn.fpoly.coffee.model;

import java.math.BigDecimal;
import java.util.List;
import com.google.gson.annotations.SerializedName;

public record Receipt(int id, String channel, @SerializedName("table_name") String tableName,
                      Payment invoice, List<BillDetail> items) {
    public record Payment(int id, BigDecimal total, String method,
                          @SerializedName("paid_at") String paidAt,
                          @SerializedName("staff_name") String staffName) {}
}
