package vn.fpoly.coffee.util;

import static vn.fpoly.coffee.util.ApiProblem.fail;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import jakarta.servlet.http.HttpServletRequest;

public final class ParamUtil {
    private ParamUtil() {}

    public static String getString(JsonObject input, String key, int max, boolean required) {
        JsonElement value = input.get(key);
        if (value != null && !value.isJsonNull() && !value.isJsonPrimitive())
            throw fail(400,"Thông tin chưa đúng định dạng.");
        String result = value == null || value.isJsonNull() ? "" : value.getAsString().strip();
        if (result.length() > max || required && result.isEmpty())
            throw fail(400,"Thông tin còn thiếu hoặc quá dài.");
        return result;
    }

    public static int getInt(JsonObject input, String key, int min, int max) {
        int value;
        try {
            value = Integer.parseInt(getString(input, key, 12, true));
        } catch (NumberFormatException ex) {
            throw fail(400,"Giá trị số chưa hợp lệ.");
        }
        if (value < min || value > max) throw fail(400,"Giá trị số ngoài giới hạn.");
        return value;
    }

    public static int getId(JsonObject input, String key) {
        return getInt(input, key, 1, Integer.MAX_VALUE);
    }

    public static int getId(HttpServletRequest request) {
        int id;
        try {
            id = Integer.parseInt(request.getParameter("id"));
        } catch (NumberFormatException ex) {
            id = 0;
        }
        if (id < 1) throw fail(400, "Mã đơn chưa hợp lệ.");
        return id;
    }

    public static boolean getBoolean(JsonObject input, String key) {
        JsonElement value = input.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean())
            throw fail(400,"Trạng thái bật/tắt chưa hợp lệ.");
        return value.getAsBoolean();
    }

    public static String filter(HttpServletRequest request, String name, int maxLength) {
        String value = request.getParameter(name);
        if (value == null) return "";
        value = value.strip();
        if (value.length() > maxLength) throw fail(400, "Bộ lọc quá dài.");
        return value;
    }

    public static int page(HttpServletRequest request) {
        String value = request.getParameter("page");
        int page = value == null ? 1 : Integer.parseInt(value);
        if (page < 1 || page > 1_000_000) throw fail(400, "Trang không hợp lệ.");
        return page;
    }
}
