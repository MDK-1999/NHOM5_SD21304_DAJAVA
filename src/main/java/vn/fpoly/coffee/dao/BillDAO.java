package vn.fpoly.coffee.dao;

import static vn.fpoly.coffee.util.InputValidator.utc;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Map;
import com.google.gson.*;
import vn.fpoly.coffee.model.Bill;
import vn.fpoly.coffee.model.OrderRequest;
import vn.fpoly.coffee.model.Receipt;
import vn.fpoly.coffee.util.JdbcUtil;

public final class BillDAO {
    private static final int PAGE_SIZE=25;
    private static final String ITEM_FIELDS=BillDetailDAO.FOR_ORDER;
    private static final String INVOICE_COLUMNS="i.id,i.total,i.method,i.paid_at,a.name staff_name";
    private static final String ORDER_FIELDS="""
        o.id,o.token,o.channel,o.status,o.table_name,o.created_at,o.total,o.cancel_reason,s.starts_at,o.arrived_at,
        DATEADD(MINUTE,s.grace_minutes,s.starts_at) pickup_deadline,
        (SELECT kind FROM dbo.PickupDispositions WHERE order_id=o.id) pickup_disposition,
        COALESCE(p.paid,0) amount_received,
        o.total-COALESCE(p.paid,0) balance_due,
        %s,
        JSON_QUERY(NULLIF((
            SELECT %s
            FROM dbo.Invoices i JOIN dbo.users a ON a.id=i.staff_id
            WHERE i.order_id=o.id FOR JSON PATH,WITHOUT_ARRAY_WRAPPER
        ),'')) invoice
        FROM dbo.bills o LEFT JOIN dbo.PickupSlots s ON s.id=o.slot_id
        OUTER APPLY (SELECT SUM(CONVERT(bigint,amount)) paid FROM dbo.ReceivedPayments WHERE order_id=o.id) p
        """.formatted(ITEM_FIELDS, INVOICE_COLUMNS);
    private static final String STAFF_FIELDS = """
        o.customer_name,o.phone,o.session_id,o.staff_id,o.content_revision,
        (SELECT name FROM dbo.users WHERE id=o.staff_id) created_by_name,
        (SELECT checkout_at FROM dbo.TableSessions WHERE id=o.session_id) checkout_at,
        (SELECT TOP(1) method FROM dbo.ReceivedPayments WHERE order_id=o.id ORDER BY received_at) payment_method,
        """;
    private static final String CUSTOMER_HISTORY = "o.pickup_code," + ORDER_FIELDS + " WHERE o.customer_id=?";
    private static final String NEWEST_FIRST = " ORDER BY o.id DESC";
    private final JdbcUtil db;
    public BillDAO(JdbcUtil db) { this.db = db; }

    public JsonObject byToken(String token, Integer customer) throws SQLException {
        return db.one("SELECT o.pickup_code," + """
            CAST(CASE WHEN o.channel='table' AND s2.closed_at IS NULL AND s2.id IS NOT NULL AND o.status='served'
                AND NOT EXISTS(SELECT 1 FROM dbo.bills b WHERE b.session_id=s2.id AND b.status NOT IN ('served','cancelled'))
                THEN 1 ELSE 0 END AS bit) can_request_checkout,
            CAST(CASE WHEN s2.checkout_at IS NULL THEN 0 ELSE 1 END AS bit) checkout_requested,
            """ + ORDER_FIELDS + """
            LEFT JOIN dbo.TableSessions s2 ON s2.id=o.session_id
            WHERE o.token=? AND (o.customer_id IS NULL OR o.customer_id=?)
            """, token, customer);
    }

    public JsonArray history(int customer) throws SQLException {
        return db.list("SELECT " + CUSTOMER_HISTORY + NEWEST_FIRST, customer);
    }

    public JsonObject historyPage(int customer, Integer before) throws SQLException {
        String sql = "SELECT TOP (" + (PAGE_SIZE + 1) + ") " + CUSTOMER_HISTORY;
        var rows = before == null ? db.list(sql + NEWEST_FIRST, customer)
                : db.list(sql + " AND o.id<?" + NEWEST_FIRST, customer, before);
        var page = new JsonObject();
        if (removeExtraRow(rows, PAGE_SIZE)) {
            page.add("nextBefore", rows.get(PAGE_SIZE - 1).getAsJsonObject().get("id"));
        }
        page.add("orders", rows);
        return page;
    }

    public Map<String,Object> queue(String search,String status,String channel,int page,int size,Integer creator) throws SQLException {
        var rows=db.list("SELECT " + STAFF_FIELDS + ORDER_FIELDS + """
            WHERE (?='' OR o.status=?) AND (?='' OR o.channel=?)
              AND (CONVERT(int,?) IS NULL OR o.staff_id=?)
              AND (?='' OR CHARINDEX(?,CONCAT('#',o.id))>0 OR CHARINDEX(?,o.phone)>0
                   OR CHARINDEX(?,o.customer_name COLLATE Latin1_General_100_CI_AI)>0
                   OR CHARINDEX(?,o.table_name COLLATE Latin1_General_100_CI_AI)>0)
            ORDER BY CASE WHEN o.status IN ('served','cancelled') THEN 1 ELSE 0 END,
              CASE WHEN o.status NOT IN ('served','cancelled') THEN COALESCE(s.starts_at,o.created_at) END,
              CASE WHEN o.status IN ('served','cancelled') THEN o.created_at END DESC,o.id
            OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
            """,status,status,channel,channel,creator,creator,search,search,search,search,search,(page-1)*size,size+1);
        boolean more=removeExtraRow(rows, size);
        var counts=db.list("""
            SELECT status,COUNT_BIG(*) total FROM dbo.bills
            WHERE status IN ('pending','preparing','ready') GROUP BY status
            """);
        return Map.of("orders",rows,"page",page,"hasNext",more,"counts",counts);
    }

    public JsonObject findForOperations(int id) throws SQLException {
        return db.one("SELECT " + STAFF_FIELDS + ORDER_FIELDS + " WHERE o.id=?", id);
    }

    public Map<String,Object> kitchen(int page) throws SQLException {
        var rows=db.list("""
            SELECT o.id,o.channel,o.status,o.table_name,o.created_at,s.starts_at,
            """ + ITEM_FIELDS + """
            FROM dbo.bills o LEFT JOIN dbo.PickupSlots s ON s.id=o.slot_id
            WHERE o.status IN ('accepted','preparing')
            ORDER BY CASE WHEN o.status='preparing' THEN 0 ELSE 1 END,
                     COALESCE(s.starts_at,o.created_at),o.id
            OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
            """,(page-1)*PAGE_SIZE,PAGE_SIZE+1);
        return Map.of("orders",rows,"page",page,"hasNext",removeExtraRow(rows, PAGE_SIZE));
    }

    private static boolean removeExtraRow(JsonArray rows, int limit) {
        if (rows.size() <= limit) return false;
        rows.remove(limit);
        return true;
    }

    public Receipt invoice(int orderId) throws SQLException {
        var invoice=db.one("""
            SELECT o.id,o.channel,o.table_name,
            %s,
            JSON_QUERY((SELECT %s
                FOR JSON PATH,WITHOUT_ARRAY_WRAPPER)) invoice
            FROM dbo.bills o JOIN dbo.Invoices i ON i.order_id=o.id
            JOIN dbo.users a ON a.id=i.staff_id
            WHERE o.id=?
            """.formatted(ITEM_FIELDS, INVOICE_COLUMNS), orderId);
        return invoice == null ? null : JdbcUtil.JSON.fromJson(invoice,Receipt.class);
    }

    public Bill place(OrderRequest order) throws SQLException {
        return save(order,null,null);
    }

    public Bill editDraft(OrderRequest replacement,int billId,int revision) throws SQLException {
        return save(replacement,billId,revision);
    }

    private Bill save(OrderRequest order,Integer editId,Integer revision) throws SQLException {
        return db.queryJson(Bill.class,
            "EXEC dbo.PlaceOrder ?,?,?,?,?,?,?,?,?,?,?,@check_item_prices=1,@edit_id=?,@expected_revision=?",
            order.requestId(), order.channel(), order.tableToken(), order.tableId(), order.slotId(), order.customerId(),
            order.staffId(), order.name(), order.phone(), JdbcUtil.JSON.toJson(order.items()), order.expectedTotal(), editId, revision);
    }

    public void setStatus(int id, int operator, String next, String reason) throws SQLException {
        db.executeUpdate("EXEC dbo.TransitionOrder ?,?,?,?", id, operator, next, reason);
    }

    public void cancel(int id, int operator, String reason) throws SQLException {
        setStatus(id,operator,"cancelled",reason);
    }

    public JsonObject confirmPayment(int id, int staff, String method, int amount, String requestId, String bankReference) throws SQLException {
        return db.queryJson(JsonObject.class, "EXEC dbo.ConfirmPayment ?,?,?,?,?,?,@return_result=1",
            id, staff, method, amount, requestId, bankReference);
    }

    public void requestCheckout(Integer session, Integer staff, String orderToken, Integer customer) throws SQLException {
        db.executeUpdate("EXEC dbo.RequestCheckout ?,?,?,?", session, staff, orderToken, customer);
    }

    public void arrivePickup(int id, int operator, String code) throws SQLException {
        db.executeUpdate("EXEC dbo.ArrivePickup ?,?,?", id, operator, code);
    }

    public void resolvePickup(int id, int operator, String kind, String reason, JsonArray waste) throws SQLException {
        db.executeUpdate("EXEC dbo.ResolvePickup ?,?,?,?,?", id, operator, kind, reason, JdbcUtil.JSON.toJson(waste));
    }

    public JsonArray revenue(LocalDate start, LocalDate end) throws SQLException {
        return db.list("""
                    SELECT o.channel,COUNT_BIG(DISTINCT p.order_id) received_orders,SUM(CONVERT(BIGINT,p.amount)) total
                    FROM dbo.ReceivedPayments p JOIN dbo.bills o ON o.id=p.order_id
                    WHERE p.received_at>=? AND p.received_at<? GROUP BY o.channel ORDER BY o.channel
                    """,utc(start.atStartOfDay()),utc(end.plusDays(1).atStartOfDay()));
    }

    public JsonObject revenueDetail(LocalDate start,LocalDate end) throws SQLException {
        String from = utc(start.atStartOfDay());
        String until = utc(end.plusDays(1).atStartOfDay());
        return db.one("""
            DECLARE @from datetime2(0)=?, @until datetime2(0)=?;
            WITH Received AS (
                SELECT order_id,CONVERT(bigint,amount) total,
                    CONVERT(char(10),DATEADD(MINUTE,420,received_at),23) paid_date
                FROM dbo.ReceivedPayments WHERE received_at>=@from AND received_at<@until
            ), Paid AS (
                SELECT order_id,CONVERT(char(10),DATEADD(MINUTE,420,paid_at),23) paid_date
                FROM dbo.Invoices WHERE paid_at>=@from AND paid_at<@until
            )
            SELECT JSON_QUERY(COALESCE((
                SELECT o.channel,SUM(r.total) total,(SELECT COUNT_BIG(*) FROM Paid p JOIN dbo.bills b ON b.id=p.order_id
                    WHERE b.channel=o.channel) invoices
                FROM Received r JOIN dbo.bills o ON o.id=r.order_id
                GROUP BY o.channel ORDER BY o.channel FOR JSON PATH
            ),N'[]')) channels,
            JSON_QUERY(COALESCE((
                SELECT r.paid_date,SUM(r.total) total,(SELECT COUNT_BIG(*) FROM Paid p WHERE p.paid_date=r.paid_date) invoices
                FROM Received r GROUP BY r.paid_date ORDER BY r.paid_date FOR JSON PATH
            ),N'[]')) days,
            JSON_QUERY(COALESCE((
                SELECT TOP(5) oi.product_id,p.name AS product_name,SUM(CONVERT(bigint,oi.quantity)) AS quantity,
                    SUM(CONVERT(bigint,oi.quantity)*oi.unit_price) AS total
                FROM Paid i JOIN dbo.bills o ON o.id=i.order_id JOIN dbo.bill_details oi ON oi.order_id=i.order_id
                JOIN dbo.drinks p ON p.id=oi.product_id
                WHERE o.status='served' AND p.is_beverage=1
                GROUP BY oi.product_id,p.name
                ORDER BY quantity DESC,total DESC,oi.product_id FOR JSON PATH
            ),N'[]')) products,
            (SELECT COUNT_BIG(*) FROM Paid) invoice_count,
            COALESCE((SELECT SUM(total) FROM Received),0) received_total,
            COALESCE((SELECT SUM(CONVERT(bigint,oi.quantity))
                FROM Paid p JOIN dbo.bill_details oi ON oi.order_id=p.order_id),0) sold_quantity
            """, from, until);
    }
}
