package vn.fpoly.coffee.util;

import static vn.fpoly.coffee.util.ApiProblem.fail;
import static vn.fpoly.coffee.util.ParamUtil.getString;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import com.google.gson.JsonObject;

public final class InputValidator {
    private static final ZoneId LOCAL=ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter SQL_TIME=DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final Pattern EMAIL = Pattern.compile(
        "[a-z0-9_%+!#$&'*=/^`{|}~-]+(?:\\.[a-z0-9_%+!#$&'*=/^`{|}~-]+)*@"
        + "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+");
    private static final Set<String> OPTION_LEVELS = Set.of("0", "25", "50", "75", "100");
    private InputValidator() {}

    public static String password(JsonObject input) {
        String password = getString(input, "password", 128, true);
        if (password.length() < 8) throw fail(400, "Mật khẩu cần ít nhất 8 ký tự.");
        return password;
    }

    public static String login(JsonObject input) {
        String login = getString(input, "login", 64, true).toLowerCase(Locale.ROOT);
        if (!login.matches("[a-z0-9._-]{3,64}"))
            throw fail(400, "Tên đăng nhập cần từ 3 ký tự và không có dấu cách.");
        return login;
    }
    public static String email(String value) {
        String normalized = value.strip().toLowerCase(Locale.ROOT);
        if (normalized.length() > 254 || normalized.indexOf('@') > 64 || !EMAIL.matcher(normalized).matches())
            throw fail(400,"Email chưa hợp lệ.");
        return normalized;
    }
    public static String phone(JsonObject input, boolean required) {
        String phone = getString(input, "phone", 15, required);
        if (!phone.isEmpty() && !phone.matches("[0-9]{9,15}"))
            throw fail(400, "Số điện thoại cần từ 9 đến 15 chữ số.");
        return phone;
    }
    public static String levels(JsonObject input, String key) {
        String value = getString(input, key, 40, false);
        if (value.isEmpty()) return value;
        var unique = new LinkedHashSet<String>();
        for (String option : value.split(",", -1)) {
            if (!OPTION_LEVELS.contains(option))
                throw fail(400, "Mức tùy chọn phải là 0, 25, 50, 75 hoặc 100.");
            unique.add(option);
        }
        return String.join(",", unique);
    }

    public static String level(JsonObject input, String key) {
        String value = getString(input, key, 3, false);
        if (!value.isEmpty() && !OPTION_LEVELS.contains(value)) throw fail(400, "Mức đường hoặc đá chưa hợp lệ.");
        return value;
    }

    public static String utc(LocalDateTime local) {
        return local.atZone(LOCAL).withZoneSameInstant(ZoneOffset.UTC).format(SQL_TIME);
    }

    public static String uuid(String value) {
        if (value == null || value.length() != 36) throw fail(400, "Mã chưa hợp lệ.");
        return UUID.fromString(value).toString();
    }

    public static String uuid(JsonObject input, String key) {
        return uuid(getString(input, key, 36, true));
    }

    public static JsonObject found(JsonObject row) {
        if (row == null) throw fail(404, "Không tìm thấy hoặc mã đã hết hiệu lực.");
        return row;
    }

    public static void changed(int count) {
        if (count == 0) throw fail(409, "Không thể cập nhật dữ liệu này.");
    }
}
