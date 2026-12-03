package com.lifting.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 数据/资源解析：优先读取工作目录下的 data/（便于现场替换性能表、口述文本），
 * 找不到再回退到 classpath（jar 内置副本）。工地离线环境下所有数据均在本地。
 */
public final class Resources {

    private Resources() {
    }

    /** 读取 data/ 下的文本文件，如 {@code readDataText("cranes.json")}。 */
    public static String readDataText(String relativePath) {
        Path external = Path.of("data", relativePath);
        if (Files.isRegularFile(external)) {
            try {
                return Files.readString(external, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new RuntimeException("读取数据文件失败: " + external, e);
            }
        }
        String resource = "/data/" + relativePath;
        try (InputStream in = Resources.class.getResourceAsStream(resource)) {
            if (in != null) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            throw new RuntimeException("读取 classpath 数据失败: " + resource, e);
        }
        throw new RuntimeException("找不到数据文件: data/" + relativePath + "（classpath 也无 " + resource + "）");
    }

    /** 读取 classpath 资源文本（如 Web 控制台 /web/console.html）。 */
    public static String readClasspathText(String resourcePath) {
        String path = resourcePath.startsWith("/") ? resourcePath : "/" + resourcePath;
        try (InputStream in = Resources.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new RuntimeException("找不到 classpath 资源: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("读取资源失败: " + path, e);
        }
    }
}
