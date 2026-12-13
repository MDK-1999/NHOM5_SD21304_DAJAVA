package vn.fpoly.coffee.model;

import java.math.BigDecimal;
import com.google.gson.annotations.SerializedName;

public final class Drink {
    private Integer id;
    @SerializedName("category_id") private Integer categoryId;
    private String name;
    private String description;
    private BigDecimal price;
    private String image;
    private String sugar;
    private String ice;
    private Boolean active;
    @SerializedName("is_beverage") private Boolean beverage;

    public Drink() {}

    public Drink(Integer id, Integer categoryId, String name, String description, BigDecimal price, String image, String sugar, String ice, Boolean active) {
        this.id = id;
        this.categoryId = categoryId;
        this.name = name;
        this.description = description;
        this.price = price;
        this.image = image;
        this.sugar = sugar;
        this.ice = ice;
        this.active = active;
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public Integer getCategoryId() { return categoryId; }
    public void setCategoryId(Integer categoryId) { this.categoryId = categoryId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public BigDecimal getPrice() { return price; }
    public void setPrice(BigDecimal price) { this.price = price; }
    public String getImage() { return image; }
    public void setImage(String image) { this.image = image; }
    public String getSugar() { return sugar; }
    public void setSugar(String sugar) { this.sugar = sugar; }
    public String getIce() { return ice; }
    public void setIce(String ice) { this.ice = ice; }
    public Boolean getActive() { return active; }
    public void setActive(Boolean active) { this.active = active; }
    public Boolean getBeverage() { return beverage; }
    public void setBeverage(Boolean beverage) { this.beverage = beverage; }
}
