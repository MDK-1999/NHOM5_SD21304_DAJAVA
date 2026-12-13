package vn.fpoly.coffee.dao;

import java.sql.SQLException;
import java.util.List;
import com.google.gson.JsonArray;
import vn.fpoly.coffee.model.Drink;
import vn.fpoly.coffee.util.JdbcUtil;

public final class DrinkDAO {
    private final JdbcUtil db;

    public DrinkDAO(JdbcUtil db) { this.db = db; }

    public List<Drink> findAll() throws SQLException {
        return db.read("SELECT id,name,category_id,description,price,image,sugar,ice,active,is_beverage FROM dbo.CatalogProducts ORDER BY id", Drink.class);
    }

    public List<Drink> findAvailable() throws SQLException {
        return db.read("""
            SELECT p.id,p.category_id,p.name,p.description,p.price,p.image,p.sugar,p.ice,p.is_beverage
            FROM dbo.CatalogProducts p JOIN dbo.categories c ON c.id=p.category_id
            WHERE p.active=1 AND c.active=1 ORDER BY c.sort_order,p.id
            """, Drink.class);
    }

    public JsonArray search(String name,Integer category,Boolean active,int offset,int limit) throws SQLException {
        return db.list("""
            SELECT id,name,category_id,description,price,image,sugar,ice,active,is_beverage FROM dbo.CatalogProducts
            WHERE (?='' OR CHARINDEX(?,name COLLATE Latin1_General_100_CI_AI)>0)
                AND (CONVERT(int,?) IS NULL OR category_id=?)
                AND (CONVERT(bit,?) IS NULL OR active=?)
            ORDER BY id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
            """,name,name,category,category,active,active,offset,limit);
    }

    public void save(Drink drink, int manager) throws SQLException {
        db.executeUpdate("EXEC dbo.SaveProduct ?,?,?,?,?,?,?,?,?,?,?", drink.getId(), drink.getName(),
                drink.getCategoryId(), drink.getDescription(), drink.getPrice(), drink.getImage(), drink.getSugar(),
                drink.getIce(), drink.getActive(), manager, drink.getBeverage());
    }

    public void archive(int id, int manager) throws SQLException {
        db.executeUpdate("EXEC dbo.SaveProduct ?,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,?,@archive=1",id,manager);
    }
}
