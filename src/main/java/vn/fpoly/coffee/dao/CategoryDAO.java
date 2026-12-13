package vn.fpoly.coffee.dao;

import java.sql.SQLException;
import java.util.List;
import vn.fpoly.coffee.model.Category;
import vn.fpoly.coffee.util.JdbcUtil;

public final class CategoryDAO {
    private final JdbcUtil db;

    public CategoryDAO(JdbcUtil db) { this.db = db; }

    public List<Category> findAll() throws SQLException {
        return db.read("SELECT id,name,description,sort_order,active FROM dbo.categories ORDER BY sort_order,id", Category.class);
    }

    public List<Category> findActive() throws SQLException {
        return db.read("SELECT id,name,description FROM dbo.categories WHERE active=1 ORDER BY sort_order,id", Category.class);
    }

    public int create(Category category) throws SQLException {
        return db.executeUpdate("INSERT dbo.categories(name,description,sort_order,active) VALUES(?,?,?,?)",
                category.getName(), category.getDescription(), category.getSortOrder(), category.getActive());
    }

    public int update(Category category) throws SQLException {
        return db.executeUpdate("UPDATE dbo.categories SET name=?,description=?,sort_order=?,active=? WHERE id=?",
                category.getName(), category.getDescription(), category.getSortOrder(), category.getActive(), category.getId());
    }

    public int delete(int id) throws SQLException {
        return db.executeUpdate("DELETE FROM dbo.categories WHERE id=?", id);
    }
}
