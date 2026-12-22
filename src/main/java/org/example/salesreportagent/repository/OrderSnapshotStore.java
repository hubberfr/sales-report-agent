package org.example.salesreportagent.repository;

import lombok.extern.slf4j.Slf4j;
import org.example.salesreportagent.domain.DatasetSnapshot;
import org.example.salesreportagent.domain.SalesOrder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** 只保存标准订单。路径由服务端生成，文件名中的摘要用于识别快照被改写的情况。 */
@Slf4j
@Component
public class OrderSnapshotStore {
    private final Path root;
    private final ObjectMapper json;

    public OrderSnapshotStore(@Value("${report.storage}") Path root, ObjectMapper json) {
        this.root = root.toAbsolutePath().normalize();
        this.json = json;
    }

    public String save(long sessionId, List<SalesOrder> orders) {
        byte[] bytes = json.writeValueAsBytes(orders);
        String name = UUID.randomUUID() + "-" + digest(bytes) + ".json";
        String relative = "snapshots/" + sessionId + "/" + name;
        Path file = root.resolve(relative);
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, bytes, StandardOpenOption.CREATE_NEW);
        } catch (IOException e) {
            throw new UncheckedIOException("无法写入订单快照", e);
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    try {
                        Files.deleteIfExists(file);
                    } catch (IOException e) {
                        log.warn("任务 {} 回滚后清理快照失败", sessionId);
                    }
                }
            }
        });
        return relative;
    }

    public List<SalesOrder> read(DatasetSnapshot snapshot) {
        Path file = root.resolve(snapshot.filePath()).normalize();
        Path folder = root.resolve("snapshots").resolve(Long.toString(snapshot.sessionId()));
        if (!folder.equals(file.getParent()) || !Files.isRegularFile(file)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "当前会话快照不可用，请检查存储目录");
        }
        try {
            byte[] bytes = Files.readAllBytes(file);
            if (!file.getFileName().toString().endsWith("-" + digest(bytes) + ".json")) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "快照内容已变更，停止计算");
            }
            return List.of(json.readValue(bytes, SalesOrder[].class));
        } catch (IOException e) {
            throw new UncheckedIOException("无法读取订单快照", e);
        }
    }

    private static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
