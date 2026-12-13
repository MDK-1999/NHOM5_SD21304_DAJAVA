package vn.fpoly.coffee.servlet;

import static vn.fpoly.coffee.util.ApiProblem.fail;
import static vn.fpoly.coffee.util.InputValidator.*;
import static vn.fpoly.coffee.util.ParamUtil.*;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import vn.fpoly.coffee.dao.BillDAO;
import vn.fpoly.coffee.dao.BillDetailDAO;
import vn.fpoly.coffee.model.Bill;
import vn.fpoly.coffee.model.OrderItem;
import vn.fpoly.coffee.model.OrderRequest;
import vn.fpoly.coffee.service.ReceiptService;
import vn.fpoly.coffee.util.PickupRateLimit;

@WebServlet(urlPatterns = {"/api/order", "/api/orders", "/api/order-edit", "/api/history", "/api/queue", "/api/kitchen",
    "/api/invoice", "/api/status", "/api/payment", "/api/checkout", "/api/pickup-arrival", "/api/pickup-resolution"}, loadOnStartup = 1)
public final class OrderServlet extends ApiServlet {
    private static final long serialVersionUID = 1L;
    private final PickupRateLimit pickupRate=new PickupRateLimit();
    private BillDAO orders;
    private ReceiptService receipts;

    @Override public void init() throws ServletException {
        super.init();
        orders = new BillDAO(db);
        receipts = new ReceiptService(orders);
    }

    @Override
    protected Object get(HttpServletRequest r, String path) throws SQLException {
        return switch (path) {
            case "/order" -> {
                Integer customer = customerId(r);
                yield found(orders.byToken(uuid(r.getParameter("code")), customer));
            }
            case "/history" -> {
                int customer = access.requireRole(r, "customer");
                String view = r.getParameter("view"), cursor = r.getParameter("before");
                if (view == null && cursor == null) yield orders.history(customer);
                if (!"page".equals(view)) throw fail(400,"Kiểu xem lịch sử chưa hợp lệ.");
                Integer before = cursor == null ? null : Integer.valueOf(cursor);
                if (before != null && before < 1) throw fail(400,"Mã phân trang chưa hợp lệ.");
                yield orders.historyPage(customer, before);
            }
            case "/kitchen" -> {
                access.requireStaff(r);
                yield orders.kitchen(page(r));
            }
            case "/invoice" -> {
                access.requireStaff(r);
                yield receipts.findPaidReceipt(getId(r));
            }
            case "/queue" -> {
                var operator = access.requireStaff(r);
                boolean manager = "manager".equals(operator.getRole());
                yield orders.queue(filter(r,"search",100),filter(r,"status",12),filter(r,"channel",10),
                    page(r),manager?10:25,"mine".equals(r.getParameter("view"))?operator.getId():null);
            }
            case "/orders" -> {
                access.requireStaff(r);
                yield found(orders.findForOperations(getId(r)));
            }
            default -> super.get(r, path);
        };
    }

    @Override
    protected Object post(HttpServletRequest r, String path, JsonObject b) throws SQLException {
        switch (path) {
            case "/orders" -> { return placeOrder(r, b); }
            case "/order-edit" -> { return editOrder(r, b); }
            case "/payment" -> { return recordPayment(r, b); }
            case "/status" -> changeStatus(r, b);
            case "/checkout" -> requestCheckout(r, b);
            case "/pickup-arrival" -> recordArrival(r, b);
            case "/pickup-resolution" -> resolvePickup(r, b);
            default -> { return super.post(r, path, b); }
        }
        return OK;
    }

    private Bill placeOrder(HttpServletRequest r, JsonObject b) throws SQLException {
        String requestId = uuid(b, "requestId"), channel = getString(b, "channel", 10, true);
        String table=null,name=null,contactPhone=null;
        Integer counterTable=null,slot=null,staff=null;
        switch(channel) {
            case "table" -> table = uuid(b, "table");
            case "pickup" -> {
                slot=getId(b,"slot");
                name=getString(b,"name",100,true);
                contactPhone=phone(b,true);
            }
            case "counter" -> {
                staff=access.requireStaff(r).getId();
                if(b.has("tableId") && !b.get("tableId").isJsonNull()) counterTable=getId(b,"tableId");
            }
            default -> throw fail(400,"Chọn hình thức nhận món.");
        }
        Integer customer=customerId(r);
        int expectedTotal=getInt(b,"expectedTotal",1,600_000_000);
        var lines=items(b);
        if("pickup".equals(channel)) pickupRate.check(r.getRemoteAddr(),requestId);
        return orders.place(new OrderRequest(requestId,channel,table,counterTable,slot,customer,staff,name,contactPhone,
            expectedTotal,lines));
    }

    private Bill editOrder(HttpServletRequest request, JsonObject body) throws SQLException {
        int staff = access.requireStaff(request).getId();
        String requestId = uuid(body, "requestId");
        int total = getInt(body, "expectedTotal", 1, 600_000_000);
        var replacement = new OrderRequest(requestId, "counter", null, null, null, null, staff,
            null, null, total, items(body));
        int id = getId(body,"id"), revision = getInt(body,"revision",0,Integer.MAX_VALUE);
        if (!body.has("lineAction")) return orders.editDraft(replacement,id,revision);
        var details = new BillDetailDAO(db);
        return switch (getString(body,"lineAction",10,true)) {
            case "add" -> details.create(id,revision,replacement,orderItem(body.get("item")));
            case "update" -> details.update(id,revision,replacement,getInt(body,"lineIndex",0,29),orderItem(body.get("item")));
            case "remove" -> details.delete(id,revision,replacement,getInt(body,"lineIndex",0,29));
            default -> throw fail(400,"Thao tác với dòng món chưa hợp lệ.");
        };
    }

    private void changeStatus(HttpServletRequest request, JsonObject body) throws SQLException {
        int staff = access.requireStaff(request).getId();
        String next = getString(body, "status", 12, true);
        if (!next.matches("accepted|cancelled|preparing|ready|served")) throw fail(400, "Trạng thái chưa hợp lệ.");
        int id = getId(body,"id");
        if ("cancelled".equals(next)) orders.cancel(id,staff,getString(body,"reason",240,true));
        else orders.setStatus(id,staff,next,null);
    }

    private JsonObject recordPayment(HttpServletRequest request, JsonObject body) throws SQLException {
        int staff = access.requireStaff(request).getId();
        String method = getString(body, "method", 10, true);
        if (!"cash".equals(method) && !"transfer".equals(method)) throw fail(400, "Phương thức chưa hợp lệ.");
        String key = getString(body, "requestId", 36, false);
        String reference = getString(body, "bankReference", 80, false);
        if (!reference.isEmpty() && !reference.matches("[a-zA-Z0-9._/-]+"))
            throw fail(400, "Mã đối soát ngân hàng chưa hợp lệ.");
        var result = orders.confirmPayment(getId(body, "id"), staff, method, getInt(body, "amount", 1, Integer.MAX_VALUE),
            key.isEmpty() ? null : uuid(key), reference.isEmpty() ? null : reference);
        result.addProperty("ok", true);
        return result;
    }

    private void requestCheckout(HttpServletRequest request, JsonObject body) throws SQLException {
        if (body.has("code")) {
            Integer customer = customerId(request);
            orders.requestCheckout(null, null, uuid(body, "code"), customer);
        } else {
            int staff = access.requireStaff(request).getId();
            orders.requestCheckout(getId(body, "sessionId"), staff, null, null);
        }
    }

    private void recordArrival(HttpServletRequest request, JsonObject body) throws SQLException {
        int staff = access.requireStaff(request).getId();
        String code = getString(body, "code", 12, true).toUpperCase(Locale.ROOT);
        if (!code.matches("[0-9A-F]{12}")) throw fail(400, "Mã nhận món cần 12 ký tự.");
        orders.arrivePickup(getId(body, "id"), staff, code);
    }

    private void resolvePickup(HttpServletRequest request, JsonObject body) throws SQLException {
        int manager = access.requireRole(request, "manager");
        String kind = getString(body, "kind", 10, true);
        if (!kind.matches("no_show|cancelled") || !(body.get("waste") instanceof JsonArray waste) || waste.size() > 30)
            throw fail(400, "Vui lòng kiểm tra cách xử lý và lượng nguyên liệu.");
        for (var element : waste) {
            if (!(element instanceof JsonObject line)) throw fail(400, "Dòng hao hụt chưa hợp lệ.");
            getId(line, "ingredientId");
            var amount = new BigDecimal(getString(line, "quantity", 13, true));
            if (amount.signum() <= 0 || amount.scale() > 3 || amount.compareTo(BigDecimal.valueOf(1_000_000)) > 0)
                throw fail(400, "Lượng nguyên liệu chưa hợp lệ.");
        }
        orders.resolvePickup(getId(body, "id"), manager, kind, getString(body, "reason", 240, true), waste);
    }

    private Integer customerId(HttpServletRequest request) throws SQLException {
        var account = access.account(request);
        if (account == null || !"customer".equals(account.getRole())) return null;
        if (Boolean.TRUE.equals(account.getPasswordChangeRequired())) throw fail(403,"Cần đổi mật khẩu tạm thời trước khi tiếp tục.");
        return account.getId();
    }

    private static List<OrderItem> items(JsonObject body) {
        if(!(body.get("items") instanceof JsonArray items) || items.isEmpty() || items.size()>30)
            throw fail(400,"Giỏ cần từ 1 đến 30 dòng món.");
        var lines=new ArrayList<OrderItem>();
        for(var element:items) lines.add(orderItem(element));
        return lines;
    }

    private static OrderItem orderItem(com.google.gson.JsonElement element) {
        if(!(element instanceof JsonObject item)) throw fail(400,"Dòng món chưa đúng định dạng.");
        return new OrderItem(getId(item,"id"),getInt(item,"quantity",1,20),
            level(item,"sugar"),level(item,"ice"),getInt(item,"expectedPrice",1,1_000_000));
    }

}
