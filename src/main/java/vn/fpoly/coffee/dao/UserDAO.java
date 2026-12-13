package vn.fpoly.coffee.dao;

import java.sql.SQLException;
import java.util.List;
import com.google.gson.JsonArray;
import jakarta.mail.MessagingException;
import vn.fpoly.coffee.model.User;
import vn.fpoly.coffee.util.JdbcUtil;

public final class UserDAO {
    public record Credentials(User account, String passwordHash) {}
    @FunctionalInterface public interface TemporaryPasswordDelivery {
        void send(String email) throws MessagingException;
    }
    private final JdbcUtil db;
    public UserDAO(JdbcUtil db) { this.db = db; }

    public void register(String login, String name, String hash, String email, String phone) throws SQLException {
        create(login, name, hash, "customer", true, email, phone);
    }

    public List<User> findManaged() throws SQLException {
        return db.read("SELECT id,name,login,role,active,email,phone FROM dbo.users WHERE role<>'manager' ORDER BY id", User.class);
    }

    public JsonArray searchManaged(String name,String email,String role,Boolean active,int offset,int limit) throws SQLException {
        return db.list("""
            SELECT id,name,login,role,active,email,phone FROM dbo.users
            WHERE role IN ('staff','customer') AND (?='' OR role=?)
                AND (?='' OR CHARINDEX(?,name COLLATE Latin1_General_100_CI_AI)>0 OR CHARINDEX(?,login)>0)
                AND (?='' OR CHARINDEX(?,email)>0)
                AND (CONVERT(bit,?) IS NULL OR active=?)
            ORDER BY id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
            """,role,role,name,name,name,email,email,active,active,offset,limit);
    }

    public void createStaff(String login,String name,String hash,boolean active,String email) throws SQLException {
        create(login, name, hash, "staff", active, email, null);
    }

    private void create(String login, String name, String hash, String role, boolean active, String email, String phone)
            throws SQLException {
        if (phone != null)
            db.executeUpdate("INSERT dbo.users(login,name,password_hash,role,active,email,phone) VALUES(?,?,?,?,?,?,?)",
                login, name, hash, role, active, email, phone);
        else if (email != null)
            db.executeUpdate("INSERT dbo.users(login,name,password_hash,role,active,email) VALUES(?,?,?,?,?,?)",
                login, name, hash, role, active, email);
        else
            db.executeUpdate("INSERT dbo.users(login,name,password_hash,role,active) VALUES(?,?,?,?,?)",
                login, name, hash, role, active);
    }

    public int updateManaged(int id,String name,boolean active,String hash,boolean editEmail,String email,String phone)
            throws SQLException {
        return db.executeUpdate("""
            UPDATE dbo.users SET name=?,active=?,password_hash=COALESCE(?,password_hash),
                email=CASE WHEN CONVERT(bit,?)=1 THEN CONVERT(varchar(254),?) ELSE email END,
                phone=CASE WHEN role='customer' THEN COALESCE(CONVERT(varchar(15),?),phone) ELSE phone END,
                password_change_required=CASE WHEN CONVERT(varchar(200),?) IS NULL THEN password_change_required ELSE 0 END
            WHERE id=? AND role IN ('staff','customer')
            """,name,active,hash,editEmail,email,phone,hash,id);
    }

    public int disableManaged(int id) throws SQLException {
        return db.executeUpdate("UPDATE dbo.users SET active=0 WHERE id=? AND role IN ('staff','customer')",id);
    }

    public Credentials credentials(String login) throws SQLException {
        return find("login",login);
    }

    public Credentials findByEmail(String email) throws SQLException {
        return find("email",email);
    }

    public Credentials credentials(int id) throws SQLException {
        return find("id",id);
    }

    public boolean changePassword(int id, String previousHash, String nextHash) throws SQLException {
        return db.executeUpdate("UPDATE dbo.users SET password_hash=?,password_change_required=0 WHERE id=? AND active=1 AND password_hash COLLATE Latin1_General_100_BIN2=?",
            nextHash, id, previousHash) == 1;
    }

    public boolean resetManagedPassword(int id,String hash,TemporaryPasswordDelivery delivery) throws SQLException,MessagingException {
        try (var connection=db.getConnection()) {
            connection.setAutoCommit(false);
            try (var statement=connection.prepareStatement("""
                UPDATE dbo.users SET password_hash=?,password_change_required=1
                OUTPUT inserted.email WHERE id=? AND role IN ('staff','customer') AND active=1 AND email<>''
                """)) {
                statement.setQueryTimeout(10);
                statement.setString(1,hash);
                statement.setInt(2,id);
                String address;
                try (var result=statement.executeQuery()) {
                    if(!result.next()) {connection.rollback();return false;}
                    address=result.getString(1);
                }
                delivery.send(address);
                connection.commit();
                return true;
            } catch (SQLException | MessagingException | RuntimeException exception) {
                try {connection.rollback();} catch (SQLException rollback) {exception.addSuppressed(rollback);}
                throw exception;
            }
        }
    }

    private Credentials find(String key,Object value) throws SQLException {
        var row=db.one("SELECT id,name,login,role,password_hash,password_change_required FROM dbo.users WHERE active=1 AND "+key+"=?",value);
        return row==null ? null : new Credentials(JdbcUtil.JSON.fromJson(row,User.class),row.get("password_hash").getAsString());
    }

    public String issueRecoveryCode(String email, String codeHash) throws SQLException {
        var issued = db.one("""
            DECLARE @issued TABLE(email VARCHAR(254));
            MERGE dbo.CustomerPasswordRecoveries WITH (HOLDLOCK) AS recovery
            USING (SELECT id,email,HASHBYTES('SHA2_256',password_hash) AS password_version,CONVERT(char(64),?) AS code_hash
                FROM dbo.users WHERE email=? AND role='customer' AND active=1) AS customer
            ON recovery.user_id=customer.id
            WHEN MATCHED AND (recovery.expires_at<=DATEADD(MINUTE,9,SYSUTCDATETIME()) OR recovery.recipient_email<>customer.email
                OR recovery.password_version<>customer.password_version)
                THEN UPDATE SET recipient_email=customer.email,password_version=customer.password_version,
                    code_hash=customer.code_hash,expires_at=DATEADD(MINUTE,10,SYSUTCDATETIME())
            WHEN NOT MATCHED THEN INSERT(user_id,recipient_email,password_version,code_hash,expires_at)
                VALUES(customer.id,customer.email,customer.password_version,customer.code_hash,DATEADD(MINUTE,10,SYSUTCDATETIME()))
            OUTPUT inserted.recipient_email INTO @issued;
            SELECT email FROM @issued
            """, codeHash, email);
        return issued == null ? null : issued.get("email").getAsString();
    }

    public void removeRecoveryCode(String codeHash) throws SQLException {
        db.executeUpdate("DELETE FROM dbo.CustomerPasswordRecoveries WHERE code_hash=?", codeHash);
    }

    private static final String VALID_RECOVERY = """
        FROM dbo.users u JOIN dbo.CustomerPasswordRecoveries r ON r.user_id=u.id
        WHERE r.code_hash=? AND r.expires_at>SYSUTCDATETIME() AND u.role='customer' AND u.active=1
            AND u.email=r.recipient_email AND HASHBYTES('SHA2_256',u.password_hash)=r.password_version
        """;

    public boolean hasRecoveryCode(String codeHash) throws SQLException {
        return db.one("SELECT u.id " + VALID_RECOVERY, codeHash) != null;
    }

    public boolean changeRecoveredPassword(String codeHash, String passwordHash) throws SQLException {
        return db.executeUpdate("UPDATE u SET password_hash=?,password_change_required=0 " + VALID_RECOVERY,
            passwordHash, codeHash) == 1;
    }
}
