package vn.fpoly.coffee.util;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JdbcUtilTest {
    @TempDir Path temp;

    @Test void defaultsToLocalSqlServerWithoutCredentials() throws Exception {
        var settings = JdbcUtil.readSettings(temp.resolve("database.properties"));
        var source = JdbcUtil.createDataSource(settings, key -> null);
        assertEquals("localhost", source.getServerName());
        assertEquals(1433, source.getPortNumber());
        assertEquals("CaPheFPOLY", source.getDatabaseName());
        assertEquals("true", source.getEncrypt());
        assertTrue(source.getTrustServerCertificate());
        assertEquals(5, source.getLoginTimeout());
        assertNull(source.getReference().get("user"));
    }

    @Test void readsBomAndUsesNamedInstanceWithoutSettingPort() throws Exception {
        Path file = Files.writeString(temp.resolve("database.properties"),
                "\uFEFFdb.instance=SQLEXPRESS\ndb.user=cafe_user\ndb.name=C\u00e0Ph\u00ea\n");
        var source = JdbcUtil.createDataSource(JdbcUtil.readSettings(file), key -> null);
        assertEquals("SQLEXPRESS", source.getInstanceName());
        assertEquals("cafe_user", source.getUser());
        assertEquals("C\u00e0Ph\u00ea", source.getDatabaseName());
        assertNull(source.getReference().get("portNumber"));
    }

    @Test void explicitPortTakesPrecedenceAndRemoteCertificateIsValidated() throws Exception {
        var settings = new Properties();
        settings.setProperty("db.port", "1440");
        settings.setProperty("db.instance", "SQLEXPRESS");
        settings.setProperty("db.name", "CafeLocal");
        var env = Map.of("FPOLY_DB_SERVER", "sql.example.test", "FPOLY_DB_PORT", "1533", "FPOLY_DB_NAME", " ");
        var source = JdbcUtil.createDataSource(settings, env::get);
        assertEquals("sql.example.test", source.getServerName());
        assertEquals(1533, source.getPortNumber());
        assertEquals("CafeLocal", source.getDatabaseName());
        assertNull(source.getReference().get("instanceName"));
        assertFalse(source.getTrustServerCertificate());
    }

    @Test void preservesLegacyUrlAndCredentialOverrides() throws Exception {
        var settings = new Properties();
        String existingUrl = "jdbc:sqlserver://localhost:1555;databaseName=CafeLegacy";
        settings.setProperty("db.url", existingUrl);
        settings.setProperty("db.port", "ignored");
        settings.setProperty("db.user", "old_user");
        var source = JdbcUtil.createDataSource(settings, key -> null);
        assertEquals(existingUrl, source.getURL());
        assertEquals("old_user", source.getUser());

        String envUrl = "jdbc:sqlserver://localhost:1556;databaseName=CafeOverride";
        var env = Map.of("FPOLY_DB_URL", envUrl, "FPOLY_DB_USER", "deploy_user");
        source = JdbcUtil.createDataSource(settings, env::get);
        assertEquals(envUrl, source.getURL());
        assertEquals("deploy_user", source.getUser());
    }

    @Test void rejectsInvalidPortsWithoutEchoingValues() {
        var settings = new Properties();
        for (String port : new String[]{"0", "65536", "not-a-port"}) {
            settings.setProperty("db.port", port);
            var failure = assertThrows(IOException.class, () -> JdbcUtil.createDataSource(settings, key -> null));
            assertTrue(failure.getMessage().contains("db.port"));
        }
    }

    @Test void rejectsWrongJdbcDriverWithoutEchoingUrl() {
        var settings = new Properties();
        settings.setProperty("db.url", "jdbc:other://localhost;password=not-a-real-secret");
        var failure = assertThrows(IOException.class, () -> JdbcUtil.createDataSource(settings, key -> null));
        assertTrue(failure.getMessage().contains("db.url"));
        assertFalse(failure.getMessage().contains("not-a-real-secret"));
    }

    @Test void explicitConfigIgnoresOtherMachinesTargetsAndLegacyCredentials() throws Exception {
        String url = "jdbc:sqlserver://localhost:1445;databaseName=CaPheFPOLYDemo;integratedSecurity=true";
        Path file = Files.writeString(temp.resolve("demo.properties"), "db.url=" + url + "\n");
        var env = Map.of("FPOLY_DB_CONFIG", file.toString(),
                "FPOLY_DB_URL", "jdbc:sqlserver://other-machine;databaseName=Old",
                "ANNHIEN_DB_USER", "previous-installation");
        var source = JdbcUtil.configuredDataSource(env::get);
        assertEquals(url, source.getURL());
        assertNull(source.getReference().get("user"));
    }

    @Test void missingExplicitConfigFailsInsteadOfFallingBack() {
        var env = Map.of("FPOLY_DB_CONFIG", temp.resolve("missing.properties").toString());
        assertTrue(assertThrows(IOException.class, () -> JdbcUtil.configuredDataSource(env::get))
                .getMessage().contains("FPOLY_DB_CONFIG"));
    }
}
