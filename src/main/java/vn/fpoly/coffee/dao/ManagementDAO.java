package vn.fpoly.coffee.dao;

import static vn.fpoly.coffee.util.ApiProblem.fail;
import static vn.fpoly.coffee.util.InputValidator.*;
import static vn.fpoly.coffee.util.ParamUtil.*;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Map;
import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import java.math.BigDecimal;
import vn.fpoly.coffee.model.Category;
import vn.fpoly.coffee.model.Drink;
import vn.fpoly.coffee.util.JdbcUtil;
import vn.fpoly.coffee.util.PasswordUtil;

public final class ManagementDAO {
    private final JdbcUtil db;
    public ManagementDAO(JdbcUtil db) { this.db = db; }

    public Map<String,?> dashboard(String section,boolean metadataOnly) throws SQLException {
        return switch(section) {
            case "menu" -> Map.of(
                "categories",new CategoryDAO(db).findAll(),
                "products",metadataOnly?java.util.List.of():new DrinkDAO(db).findAll(),
                "priceChanges",db.list("""
                    SELECT TOP(50) e.id,p.name,e.old_price,e.new_price,e.occurred_at,a.name actor_name
                    FROM dbo.ProductPriceEvents e JOIN dbo.drinks p ON p.id=e.product_id
                    JOIN dbo.users a ON a.id=e.actor_id ORDER BY e.id DESC
                    """));
            case "tables" -> Map.of("tables",db.list("""
                SELECT t.id,t.name,t.token,t.active,s.id session_id,s.opened_at,
                    (SELECT COUNT(*) FROM dbo.bills o WHERE o.session_id=s.id) order_count,
                    (SELECT COUNT(*) FROM dbo.bills o LEFT JOIN dbo.Invoices i ON i.order_id=o.id
                     WHERE o.session_id=s.id AND o.status<>'cancelled' AND (o.status<>'served' OR i.id IS NULL)) unfinished
                FROM dbo.CafeTables t LEFT JOIN dbo.TableSessions s ON s.table_id=t.id AND s.closed_at IS NULL
                ORDER BY t.id
                """));
            case "slots" -> Map.of("slots",db.list("""
                SELECT TOP(60) id,starts_at,capacity,active,grace_minutes,
                       CAST(CASE WHEN starts_at<=SYSUTCDATETIME() THEN 1 ELSE 0 END AS BIT) AS expired
                FROM dbo.PickupSlots
                ORDER BY CASE WHEN active=1 AND starts_at>SYSUTCDATETIME() THEN 0 ELSE 1 END,
                         CASE WHEN active=1 AND starts_at>SYSUTCDATETIME() THEN starts_at END,
                         starts_at DESC
                """));
            case "people" -> {
                var shifts=db.list("SELECT TOP(50) s.id,s.staff_id,a.name,s.starts_at,s.ends_at FROM dbo.Shifts s JOIN dbo.users a ON a.id=s.staff_id ORDER BY s.starts_at DESC");
                yield metadataOnly
                    ? Map.of("staffForShift",db.list("SELECT id,name FROM dbo.users WHERE role='staff' AND active=1 ORDER BY name,id"),"shifts",shifts)
                    : Map.of("accounts",new UserDAO(db).findManaged(),"shifts",shifts);
            }
            case "ingredients" -> Map.of("ingredients",db.list("SELECT id,name,unit FROM dbo.Ingredients ORDER BY name,id"));
            case "stock" -> {
                var data=new java.util.LinkedHashMap<String,JsonArray>();
                data.put("ingredients",db.list("SELECT i.id,i.name,i.unit,COALESCE(SUM(m.quantity),0) stock FROM dbo.Ingredients i LEFT JOIN dbo.StockMoves m ON m.ingredient_id=i.id GROUP BY i.id,i.name,i.unit ORDER BY i.name"));
                data.put("moves",db.list("SELECT TOP(50) m.id,m.kind,m.quantity,m.note,m.created_at,i.name,i.unit,a.name staff_name FROM dbo.StockMoves m JOIN dbo.Ingredients i ON i.id=m.ingredient_id JOIN dbo.users a ON a.id=m.staff_id ORDER BY m.id DESC"));
                if(metadataOnly) data.put("pickupWaste",db.list("""
                    SELECT TOP(50) w.order_id,w.quantity,i.name,i.unit,d.kind,d.occurred_at,u.name staff_name
                    FROM dbo.PickupWaste w JOIN dbo.PickupDispositions d ON d.order_id=w.order_id
                    JOIN dbo.Ingredients i ON i.id=w.ingredient_id JOIN dbo.users u ON u.id=d.actor_id
                    ORDER BY d.occurred_at DESC,w.order_id DESC,i.id
                    """));
                yield data;
            }
            default -> throw fail(400,"Mục quản lý chưa hợp lệ.");
        };
    }

    public Map<String,?> search(String section,String name,Integer category,String email,String role,Boolean active,int page) throws SQLException {
        int size=10, offset=(page-1)*size;
        JsonArray rows=switch(section) {
            case "menu" -> new DrinkDAO(db).search(name,category,active,offset,size+1);
            case "people" -> new UserDAO(db).searchManaged(name,email,role,active,offset,size+1);
            default -> throw fail(400,"Mục tìm kiếm chưa hợp lệ.");
        };
        boolean hasNext=rows.size()>size;
        if(hasNext) rows.remove(size);
        return Map.of("rows",rows,"page",page,"hasNext",hasNext);
    }

    public void saveEntity(int manager,JsonObject b) throws SQLException {
        int id=b.has("id")?getInt(b,"id",0,Integer.MAX_VALUE):0;
        String entity = getString(b, "entity", 20, true);
        switch(entity) {
            case "category" -> {
                var dao=new CategoryDAO(db);
                var category=new Category(id,getString(b,"name",80,true),getString(b,"description",200,false),
                        getInt(b,"sort_order",0,9999),getBoolean(b,"active"));
                if(id==0) dao.create(category);
                else changed(dao.update(category));
            }
            case "category_delete" -> {
                if (id == 0) throw fail(400,"Thiếu mã danh mục.");
                try {
                    if (new CategoryDAO(db).delete(id) == 0) throw fail(404,"Không tìm thấy danh mục.");
                } catch (SQLException ex) {
                    if (ex.getErrorCode() == 547) throw fail(409,"Danh mục đang có món. Hãy tắt danh mục hoặc chuyển các món sang danh mục khác.");
                    throw ex;
                }
            }
            case "product" -> {
                String image=getString(b,"image",80,false);
                if(!image.matches("[a-z0-9-]*")) throw fail(400,"Mã ảnh chưa hợp lệ.");
                var drink=new Drink(id,getId(b,"category_id"),getString(b,"name",100,true),
                    getString(b,"description",240,false),BigDecimal.valueOf(getInt(b,"price",1,1000000)),
                    image,levels(b,"sugar"),levels(b,"ice"),getBoolean(b,"active"));
                if (b.has("is_beverage")) drink.setBeverage(getBoolean(b,"is_beverage"));
                new DrinkDAO(db).save(drink,manager);
            }
            case "product_archive" -> new DrinkDAO(db).archive(getId(b,"id"),manager);
            case "account_disable" -> changed(new UserDAO(db).disableManaged(getId(b,"id")));
            case "table" -> db.executeUpdate("EXEC dbo.SaveCafeTable ?,?,?,?",id,manager,getString(b,"name",40,true),getBoolean(b,"active"));
            case "session_open" -> db.executeUpdate("EXEC dbo.ManageTableSession ?,?,'open',NULL,?",
                id,manager,uuid(b,"requestId"));
            case "session_close", "rotate" -> db.executeUpdate("EXEC dbo.ManageTableSession ?,?,?,?",
                id,manager,"rotate".equals(entity)?"rotate":"close",getId(b,"sessionId"));
            case "slot" -> {
                int capacity=getInt(b,"capacity",1,200);
                Integer grace=b.has("grace_minutes")?getInt(b,"grace_minutes",5,180):null;
                boolean active=getBoolean(b,"active");
                if(id==0) {
                    String startsAt=utc(LocalDateTime.parse(getString(b,"starts_at",25,true)));
                    int inserted=db.executeUpdate("""
                        INSERT dbo.PickupSlots(starts_at,capacity,active,grace_minutes)
                        SELECT ?,?,?,COALESCE(?,30) WHERE CONVERT(DATETIME2(0),?,126)>SYSUTCDATETIME()
                        """,startsAt,capacity,active,grace,startsAt);
                    if(inserted==0) throw fail(400,"Giờ nhận phải ở tương lai.");
                }
                else db.executeUpdate("EXEC dbo.UpdatePickupSlot ?,?,?,?",id,capacity,active,grace);
            }
            case "account" -> {
                var dao=new UserDAO(db);
                String address=getString(b,"email",254,false);
                String accountEmail=address.isEmpty()?null:email(address);
                String name=getString(b,"name",100,true);
                if(id==0) dao.createStaff(login(b),name,PasswordUtil.hash(password(b)),getBoolean(b,"active"),accountEmail);
                else {
                    String secret=getString(b,"password",128,false);
                    String hash=secret.isEmpty()?null:PasswordUtil.hash(password(b));
                    String contactPhone=phone(b,false);
                    boolean active=getBoolean(b,"active");
                    changed(dao.updateManaged(id,name,active,hash,b.has("email"),accountEmail,
                        contactPhone.isEmpty()?null:contactPhone));
                }
            }
            case "shift" -> {
                int staff=getId(b,"staff_id");
                LocalDateTime start=LocalDateTime.parse(getString(b,"starts_at",25,true)),end=LocalDateTime.parse(getString(b,"ends_at",25,true));
                if(!end.isAfter(start)) throw fail(400,"Giờ kết thúc phải sau giờ bắt đầu.");
                changed(db.executeUpdate("INSERT dbo.Shifts(staff_id,starts_at,ends_at) SELECT id,?,? FROM dbo.users WHERE id=? AND role='staff' AND active=1",utc(start),utc(end),staff));
            }
            case "ingredient" -> db.executeUpdate("EXEC dbo.SaveIngredient ?,?,?,?",id,manager,
                getString(b,"name",100,true),getString(b,"unit",20,true));
            case "move" -> {
                String kind=getString(b,"kind",10,true);
                var quantity=new java.math.BigDecimal(getString(b,"quantity",18,true));
                if(quantity.scale()>3 || quantity.abs().compareTo(java.math.BigDecimal.valueOf(1000000))>0 || quantity.signum()==0 || !kind.matches("in|out|adjust"))
                    throw fail(400,"Số lượng kho chưa hợp lệ.");
                if(kind.equals("in")) quantity=quantity.abs();
                if(kind.equals("out")) quantity=quantity.abs().negate();
                db.executeUpdate("EXEC dbo.RecordStockMove ?,?,?,?,?,?",
                    getId(b,"ingredient_id"),manager,kind,quantity,getString(b,"note",240,true),
                    uuid(b,"requestId"));
            }
            default -> throw fail(404,"Không tìm thấy chức năng.");
        }
    }

}
