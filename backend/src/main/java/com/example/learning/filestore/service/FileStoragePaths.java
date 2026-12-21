package com.example.learning.filestore.service;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;

/**
 * 文件存储路径管理：统一分片目录与最终文件目录，防止路径穿越。
 */
@Component
public class FileStoragePaths {

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    @Value("${app.file.storage-root:./data/files}")
    private String storageRoot;

    private Path root;

    @PostConstruct
    public void init() {
        root = Paths.get(storageRoot).toAbsolutePath().normalize();
        try {
            Files.createDirectories(root.resolve("files"));
            Files.createDirectories(root.resolve("chunks"));
        } catch (IOException e) {
            throw new IllegalStateException("初始化文件存储目录失败: " + root, e);
        }
    }

    public Path root() {
        return root;
    }

    public Path chunkDir(String fileKey) {
        return root.resolve("chunks").resolve(fileKey);
    }

    public Path chunkPath(String fileKey, int chunkIndex) {
        return chunkDir(fileKey).resolve(String.format("%06d.part", chunkIndex));
    }

    public void createChunkDir(String fileKey) throws IOException {
        Files.createDirectories(chunkDir(fileKey));
    }

    public Path finalDir() throws IOException {
        Path dir = root.resolve("files").resolve(YearMonth.now().format(MONTH));
        Files.createDirectories(dir);
        return dir;
    }

    public Path finalPath(String fileKey, String originalName) throws IOException {
        return finalDir().resolve(fileKey + "_" + sanitize(originalName));
    }

    /** 将绝对路径转换为相对 storage-root 的路径（统一使用 / 分隔）。 */
    public String relative(Path path) {
        return root.relativize(path).toString().replace('\\', '/');
    }

    public Path resolveRelative(String relativePath) {
        Path path = root.resolve(relativePath).normalize();
        if (!path.startsWith(root)) {
            throw new IllegalArgumentException("非法文件路径: " + relativePath);
        }
        return path;
    }

    public void deleteChunkDir(String fileKey) {
        Path dir = chunkDir(fileKey);
        if (!Files.exists(dir)) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            walk.sorted((a, b) -> b.compareTo(a)).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // 清理失败不影响主流程
                }
            });
        } catch (IOException ignored) {
            // 清理失败不影响主流程
        }
    }

    /** 去除路径分隔符与控制字符，避免文件名穿越目录。 */
    public static String sanitize(String originalName) {
        String name = originalName == null ? "unnamed" : originalName;
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (name.isEmpty()) {
            name = "unnamed";
        }
        return name.length() > 180 ? name.substring(name.length() - 180) : name;
    }
}
