package vn.fpoly.coffee.util;

import java.util.ArrayList;
import java.util.List;
import jakarta.servlet.ServletContext;

public final class FileUtil {
    private FileUtil() {}

    public static List<String> menuImages(ServletContext context) {
        var assets = context.getResourcePaths("/images/");
        if (assets == null) return List.of();
        var images = new ArrayList<String>();
        for (String path : assets) {
            if (!path.matches("/images/[a-z0-9-]+\\.jpg")) continue;
            String name = path.substring("/images/".length(), path.length() - 4);
            if (!"hero".equals(name) && !"fpoly-banner".equals(name)) images.add(name);
        }
        images.sort(String::compareTo);
        return List.copyOf(images);
    }
}
