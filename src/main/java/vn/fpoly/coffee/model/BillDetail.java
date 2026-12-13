package vn.fpoly.coffee.model;

import java.math.BigDecimal;
import com.google.gson.annotations.SerializedName;

public final class BillDetail {
    private Integer id;
    @SerializedName("order_id") private Integer orderId;
    @SerializedName("product_id") private Integer productId;
    @SerializedName("product_name") private String productName;
    @SerializedName("unit_price") private BigDecimal unitPrice;
    private Integer quantity;
    private String sugar;
    private String ice;

    public BillDetail() {}

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public Integer getOrderId() { return orderId; }
    public void setOrderId(Integer orderId) { this.orderId = orderId; }
    public Integer getProductId() { return productId; }
    public void setProductId(Integer productId) { this.productId = productId; }
    public String getProductName() { return productName; }
    public void setProductName(String productName) { this.productName = productName; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public void setUnitPrice(BigDecimal unitPrice) { this.unitPrice = unitPrice; }
    public Integer getQuantity() { return quantity; }
    public void setQuantity(Integer quantity) { this.quantity = quantity; }
    public String getSugar() { return sugar; }
    public void setSugar(String sugar) { this.sugar = sugar; }
    public String getIce() { return ice; }
    public void setIce(String ice) { this.ice = ice; }
}
