package vn.fpoly.coffee.servlet;

import static vn.fpoly.coffee.util.ParamUtil.getId;
import java.io.IOException;
import java.sql.SQLException;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.*;
import vn.fpoly.coffee.dao.*;
import vn.fpoly.coffee.service.ReceiptService;
import vn.fpoly.coffee.util.*;

@WebServlet("/invoice.html")
public final class ReceiptServlet extends HttpServlet {
    private static final long serialVersionUID = 1L;
    private ReceiptService receipts;
    private SessionAccess access;

    @Override public void init() {
        var db = DatabaseContext.db(getServletContext());
        access = new SessionAccess(new UserDAO(db));
        receipts = new ReceiptService(new BillDAO(db));
    }

    @Override protected void doGet(HttpServletRequest request,HttpServletResponse response)
            throws IOException,ServletException {
        response.setHeader("Cache-Control","no-store");
        try {
            access.requireStaff(request);
            request.setAttribute("receipt", receipts.findPaidReceipt(getId(request)));
        } catch (ApiProblem ex) {
            response.setStatus(ex.status());
            request.setAttribute("problem",ex.getMessage());
        } catch (SQLException ex) {
            log("Receipt SQL state " + ex.getSQLState() + ", code " + ex.getErrorCode());
            response.setStatus(503);
            request.setAttribute("problem","Chưa tải được phiếu. Vui lòng thử lại.");
        }
        request.getRequestDispatcher("/WEB-INF/views/receipt.jsp").forward(request,response);
    }
}
