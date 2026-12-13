package vn.fpoly.coffee.service;

import static vn.fpoly.coffee.util.ApiProblem.fail;
import java.sql.SQLException;
import vn.fpoly.coffee.dao.BillDAO;
import vn.fpoly.coffee.model.Receipt;

public final class ReceiptService {
    private final BillDAO bills;

    public ReceiptService(BillDAO bills) { this.bills = bills; }

    public Receipt findPaidReceipt(int orderId) throws SQLException {
        var receipt = bills.invoice(orderId);
        if (receipt == null) throw fail(404, "Không tìm thấy phiếu thanh toán cho đơn này.");
        return receipt;
    }
}
