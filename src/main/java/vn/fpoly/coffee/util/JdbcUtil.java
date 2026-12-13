package vn.fpoly.coffee.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.function.Function;
import com.google.gson.*;
import com.microsoft.sqlserver.jdbc.SQLServerDataSource;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

public final class JdbcUtil implements AutoCloseable {
    public static final Gson JSON = new Gson();
    private static final String JDBC_PREFIX = "jdbc:sqlserver://";
    private final HikariDataSource pool;

    public JdbcUtil() throws IOException {
        var config = new HikariConfig();
        config.setPoolName("FPOLY-SQL");
        config.setDataSource(configuredDataSource(System::getenv));
        config.setMaximumPoolSize(10);
        config.setMinimumIdle(2);
        config.setConnectionTimeout(5_000);
        config.setValidationTimeout(2_000);
        config.setInitializationFailTimeout(-1);
        pool = new HikariDataSource(config);
    }

    @Override public void close() { pool.close(); }

    static SQLServerDataSource configuredDataSource(Function<String,String> environment) throws IOException {
        String explicit = environment.apply("FPOLY_DB_CONFIG");
        if (explicit == null || explicit.isBlank()) {
            Path path = FpolyConfig.configurationFile("database.properties");
            return createDataSource(readSettings(path), environment);
        }
        Path path = Path.of(explicit);
        if (!Files.isRegularFile(path)) {
            throw new IOException("Cannot read FPOLY_DB_CONFIG at " + path);
        }
        return createDataSource(readSettings(path), name -> switch (name) {
            case "FPOLY_DB_USER", "FPOLY_DB_PASSWORD" -> environment.apply(name);
            default -> null;
        });
    }

    public static Properties readSettings(Path path) throws IOException {
        Properties settings = new Properties();
        if (Files.notExists(path)) return settings;
        try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            // Accept UTF-8 files saved with a BOM by Windows editors.
            reader.mark(1);
            if (reader.read() != '\uFEFF') reader.reset();
            settings.load(reader);
        } catch (IllegalArgumentException ex) {
            throw new IOException("Invalid Java properties file: " + path, ex);
        }
        return settings;
    }

    static SQLServerDataSource createDataSource(Properties settings, Function<String,String> environment) throws IOException {
        SQLServerDataSource source = new SQLServerDataSource();
        String url = option(settings, environment, "URL", "");
        if (!url.isEmpty()) {
            if (!url.regionMatches(true, 0, JDBC_PREFIX, 0, JDBC_PREFIX.length())) {
                throw new IOException("db.url / FPOLY_DB_URL must start with " + JDBC_PREFIX);
            }
            source.setURL(url);
        } else {
            String server = option(settings, environment, "SERVER", "localhost");
            String port = option(settings, environment, "PORT", "");
            String instance = option(settings, environment, "INSTANCE", "");
            source.setServerName(server);
            source.setDatabaseName(option(settings, environment, "NAME", "CaPheFPOLY"));
            if (port.isEmpty() && !instance.isEmpty()) source.setInstanceName(instance);
            else source.setPortNumber(port.isEmpty() ? 1433 : parsePort(port));
            source.setEncrypt("true");
            source.setTrustServerCertificate("localhost".equalsIgnoreCase(server) || "127.0.0.1".equals(server)
                    || "::1".equals(server) || "[::1]".equals(server));
            source.setLoginTimeout(5);
        }

        String user = option(settings, environment, "USER", "");
        String password = setting(settings, environment, "PASSWORD");
        if (!user.isEmpty()) source.setUser(user);
        if (password != null) source.setPassword(password);
        return source;
    }

    private static String setting(Properties settings, Function<String,String> environment, String key) {
        String env = FpolyConfig.environment(environment, "DB_" + key);
        return env != null && !env.isBlank() ? env : settings.getProperty("db." + key.toLowerCase(Locale.ROOT));
    }

    private static String option(Properties settings, Function<String,String> environment, String key, String fallback) {
        String value = setting(settings, environment, key);
        return value == null || value.isBlank() ? fallback : value.strip();
    }

    private static int parsePort(String value) throws IOException {
        try {
            int port = Integer.parseInt(value);
            if (port >= 1 && port <= 65535) return port;
        } catch (NumberFormatException ignored) {
            // Use the same configuration error for non-numeric and out-of-range ports.
        }
        throw new IOException("db.port / FPOLY_DB_PORT must be a port number from 1 to 65535.");
    }

    public JsonArray list(String sql,Object... params) throws SQLException {
        return queryJson(JsonArray.class, sql + " FOR JSON PATH", params);
    }

    public JsonObject one(String sql,Object... params) throws SQLException {
        JsonArray rows = list(sql,params);
        return rows.isEmpty() ? null : rows.get(0).getAsJsonObject();
    }

    public <T> List<T> read(String sql,Class<T> entity,Object... params) throws SQLException {
        List<T> result = new ArrayList<>();
        for (JsonElement row : list(sql,params)) result.add(JSON.fromJson(row,entity));
        return result;
    }

    public Connection getConnection() throws SQLException {
        return pool.getConnection();
    }

    public <T> T queryJson(Class<T> type, String sql, Object... params) throws SQLException {
        return JSON.fromJson(executeQuery(sql, params), type);
    }

    public String executeQuery(String sql,Object... params) throws SQLException {
        try (var connection = getConnection(); var command = connection.prepareStatement(sql)) {
            bindParameters(command, params);
            try (var rows = command.executeQuery()) {
                var json = new StringBuilder();
                while (rows.next()) json.append(rows.getNString(1));
                return json.isEmpty() ? "[]" : json.toString();
            }
        }
    }

    public int executeUpdate(String sql,Object... params) throws SQLException {
        for (int attempt = 1; ; attempt++) {
            try (var connection = getConnection(); var command = connection.prepareStatement(sql)) {
                bindParameters(command, params);
                return command.executeUpdate();
            } catch (SQLException error) {
                // SQL Server has rolled back the deadlock victim. Network errors are not safe to replay.
                if (error.getErrorCode() != 1205 || attempt == 3) throw error;
            }
        }
    }

    private static void bindParameters(PreparedStatement command, Object[] params) throws SQLException {
        command.setQueryTimeout(15);
        for (int i = 0; i < params.length; i++) command.setObject(i + 1, params[i]);
    }
}
