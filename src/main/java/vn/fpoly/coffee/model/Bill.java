package vn.fpoly.coffee.model;

import java.math.BigDecimal;
import com.google.gson.annotations.SerializedName;

public final class Bill {
    private Integer id;
    private String token;
    private BigDecimal total;
    private String status;
    private String channel;
    @SerializedName("created_at") private String createdAt;
    @SerializedName("customer_id") private Integer customerId;
    @SerializedName("staff_id") private Integer staffId;
    @SerializedName("table_id") private Integer tableId;
    @SerializedName("slot_id") private Integer slotId;
    @SerializedName("pickup_code") private String pickupCode;
    @SerializedName("content_revision") private Integer contentRevision;

    public Bill() {}

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public String getToken() { return token; }
    public void setToken(String token) { this.token = token; }
    public BigDecimal getTotal() { return total; }
    public void setTotal(BigDecimal total) { this.total = total; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getChannel() { return channel; }
    public void setChannel(String channel) { this.channel = channel; }
    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
    public Integer getCustomerId() { return customerId; }
    public void setCustomerId(Integer customerId) { this.customerId = customerId; }
    public Integer getStaffId() { return staffId; }
    public void setStaffId(Integer staffId) { this.staffId = staffId; }
    public Integer getTableId() { return tableId; }
    public void setTableId(Integer tableId) { this.tableId = tableId; }
    public Integer getSlotId() { return slotId; }
    public void setSlotId(Integer slotId) { this.slotId = slotId; }
    public String getPickupCode() { return pickupCode; }
    public void setPickupCode(String pickupCode) { this.pickupCode = pickupCode; }
    public Integer getContentRevision() { return contentRevision; }
    public void setContentRevision(Integer contentRevision) { this.contentRevision = contentRevision; }
}
