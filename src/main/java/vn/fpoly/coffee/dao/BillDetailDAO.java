package vn.fpoly.coffee.dao;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import vn.fpoly.coffee.model.Bill;
import vn.fpoly.coffee.model.BillDetail;
import vn.fpoly.coffee.model.OrderItem;
import vn.fpoly.coffee.model.OrderRequest;
import static vn.fpoly.coffee.util.ApiProblem.fail;
import vn.fpoly.coffee.util.JdbcUtil;

public final class BillDetailDAO {
    private static final String ITEM_COLUMNS = "product_id,product_name,unit_price,quantity,sugar,ice";
    static final String FOR_ORDER =
        "JSON_QUERY((SELECT " + ITEM_COLUMNS + " FROM dbo.bill_details WHERE order_id=o.id ORDER BY id FOR JSON PATH)) items\n";

    private final JdbcUtil db;

    public BillDetailDAO(JdbcUtil db) { this.db = db; }

    public List<BillDetail> findByBill(int billId) throws SQLException {
        return db.read("SELECT id,order_id," + ITEM_COLUMNS + " FROM dbo.bill_details WHERE order_id=? ORDER BY id", BillDetail.class, billId);
    }

    public Bill create(int billId, int revision, OrderRequest draft, OrderItem item) throws SQLException {
        var lines = new ArrayList<>(draft.items());
        lines.add(item);
        return saveDraft(billId,revision,draft,lines);
    }

    public Bill update(int billId, int revision, OrderRequest draft, int index, OrderItem item) throws SQLException {
        var lines = new ArrayList<>(draft.items());
        checkIndex(index,lines.size());
        lines.set(index,item);
        return saveDraft(billId,revision,draft,lines);
    }

    public Bill delete(int billId, int revision, OrderRequest draft, int index) throws SQLException {
        var lines = new ArrayList<>(draft.items());
        checkIndex(index,lines.size());
        lines.remove(index);
        return saveDraft(billId,revision,draft,lines);
    }

    private static void checkIndex(int index, int size) {
        if (index < 0 || index >= size) throw fail(400,"Dòng món chưa hợp lệ.");
    }

    private Bill saveDraft(int billId, int revision, OrderRequest draft, List<OrderItem> lines) throws SQLException {
        if (lines.isEmpty() || lines.size()>30) throw fail(400,"Giỏ cần từ 1 đến 30 dòng món.");
        var replacement = new OrderRequest(draft.requestId(),"counter",null,null,null,null,draft.staffId(),
            null,null,draft.expectedTotal(),lines);
        return new BillDAO(db).editDraft(replacement,billId,revision);
    }
}
