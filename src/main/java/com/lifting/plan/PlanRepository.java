package com.lifting.plan;

import com.lifting.domain.LiftPlan;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * 本地 JSON 文件方案库（工地网络不稳时的离线持久化）：
 * 每个方案一个 {@code plans/<id>.json}，原子写入（临时文件 + move）。
 */
public class PlanRepository {

    private final Path plansDir;

    public PlanRepository(Path homeDir) {
        this.plansDir = homeDir.resolve("plans");
        try {
            Files.createDirectories(plansDir);
        } catch (IOException e) {
            throw new UncheckedIOException("无法创建方案目录: " + plansDir, e);
        }
    }

    public synchronized void save(LiftPlan plan) {
        Path target = plansDir.resolve(plan.id + ".json");
        Path tmp = plansDir.resolve(plan.id + ".json.tmp");
        try {
            Files.writeString(tmp, PlanJson.toJson(plan), StandardCharsets.UTF_8);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("保存方案失败: " + target, e);
        }
    }

    public synchronized Optional<LiftPlan> find(String id) {
        Path f = plansDir.resolve(id + ".json");
        if (!Files.isRegularFile(f)) {
            return Optional.empty();
        }
        try {
            return Optional.of(PlanJson.fromJson(Files.readString(f, StandardCharsets.UTF_8)));
        } catch (IOException e) {
            throw new UncheckedIOException("读取方案失败: " + f, e);
        }
    }

    public synchronized List<LiftPlan> all() {
        try (Stream<Path> files = Files.list(plansDir)) {
            return files.filter(p -> p.getFileName().toString().endsWith(".json"))
                    .map(p -> {
                        try {
                            return PlanJson.fromJson(Files.readString(p, StandardCharsets.UTF_8));
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    })
                    .sorted(Comparator.comparing((LiftPlan p) -> p.createdAt == null ? "" : p.createdAt).reversed())
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Path plansDir() {
        return plansDir;
    }
}
