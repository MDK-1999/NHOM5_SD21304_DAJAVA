package vn.fpoly.coffee.dao;

import java.sql.SQLException;
import java.util.Map;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import vn.fpoly.coffee.util.JdbcUtil;

public final class MenuDAO {
    private static final String OPEN_TABLES = """
        SELECT t.id,t.name FROM dbo.CafeTables t JOIN dbo.TableSessions s ON s.table_id=t.id
        WHERE t.active=1 AND s.closed_at IS NULL
        """;
    private final JdbcUtil db;
    public MenuDAO(JdbcUtil db) { this.db = db; }

    public Map<String, ?> menu() throws SQLException {
        return Map.of(
                "categories",new CategoryDAO(db).findActive(),
                "products",new DrinkDAO(db).findAvailable());
    }

    public JsonArray slots() throws SQLException {
        return db.list("""
                SELECT s.id,s.starts_at,s.grace_minutes,s.capacity-COUNT(o.id) remaining
                FROM dbo.PickupSlots s LEFT JOIN dbo.bills o ON o.slot_id=s.id
                    AND (o.status<>'cancelled' OR EXISTS(SELECT 1 FROM dbo.PickupDispositions d WHERE d.order_id=o.id))
                WHERE s.active=1 AND s.starts_at>SYSUTCDATETIME()
                GROUP BY s.id,s.starts_at,s.capacity,s.grace_minutes ORDER BY s.starts_at
                """);
    }

    public JsonObject table(String token) throws SQLException {
        return db.one(OPEN_TABLES + " AND t.token=?", token);
    }

    public JsonArray activeTables() throws SQLException {
        return db.list(OPEN_TABLES + " ORDER BY t.name");
    }
}
