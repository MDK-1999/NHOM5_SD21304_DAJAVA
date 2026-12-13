package vn.fpoly.coffee.model;

import com.google.gson.annotations.SerializedName;

public final class Category {
    private Integer id;
    private String name;
    private String description;
    @SerializedName("sort_order") private Integer sortOrder;
    private Boolean active;

    public Category() {}

    public Category(Integer id, String name, String description, Integer sortOrder, Boolean active) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.sortOrder = sortOrder;
        this.active = active;
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    public Boolean getActive() { return active; }
    public void setActive(Boolean active) { this.active = active; }
}
