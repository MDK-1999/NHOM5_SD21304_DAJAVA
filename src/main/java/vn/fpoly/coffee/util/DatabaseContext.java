package vn.fpoly.coffee.util;

import java.io.IOException;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import jakarta.servlet.annotation.WebListener;

@WebListener
public final class DatabaseContext implements ServletContextListener {
    private static final String KEY = DatabaseContext.class.getName();

    public static JdbcUtil db(ServletContext context) {
        return (JdbcUtil) context.getAttribute(KEY);
    }

    @Override public void contextInitialized(ServletContextEvent event) {
        try {
            event.getServletContext().setAttribute(KEY, new JdbcUtil());
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to read FPOLY database configuration.", ex);
        }
    }

    @Override public void contextDestroyed(ServletContextEvent event) {
        var context = event.getServletContext();
        var database = db(context);
        if (database != null) database.close();
        context.removeAttribute(KEY);
    }
}
