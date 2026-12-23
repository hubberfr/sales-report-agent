package org.example.salesreportagent.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/** 快照和报表使用各自的任务目录。路径由服务端生成，文件名中的摘要用于识别快照被改写的情况。 */
@Slf4j
@Component
public class LocalFileStore {
    private final Path root;

    public LocalFileStore(@Value("${report.storage}") Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    public enum Kind {
        SNAPSHOT("snapshots", ".json"), REPORT("reports", ".html");

        private final String folder;
        private final String suffix;

        Kind(String folder, String suffix) {
            this.folder = folder;
            this.suffix = suffix;
        }
    }

    public String save(Kind kind, long sessionId, byte[] bytes) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("保存文件需要事务");
        }
        String name = UUID.randomUUID() + "-" + digest(bytes) + kind.suffix;
        String relative = kind.folder + "/" + sessionId + "/" + name;
        Path file = root.resolve(relative);
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, bytes, StandardOpenOption.CREATE_NEW);
        } catch (IOException e) {
            throw new UncheckedIOException("无法写入文件", e);
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    try {
                        Files.deleteIfExists(file);
                    } catch (IOException e) {
                        log.warn("任务 {} 回滚后清理文件失败", sessionId);
                    }
                }
            }
        });
        return relative;
    }

    public byte[] read(Kind kind, long sessionId, Path relative) {
        Path file = root.resolve(relative).normalize();
        Path folder = root.resolve(kind.folder).resolve(Long.toString(sessionId));
        if (!folder.equals(file.getParent()) || !Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "当前会话文件不可用，请检查存储目录");
        }
        try {
            byte[] bytes = Files.readAllBytes(file);
            if (!file.getFileName().toString().endsWith("-" + digest(bytes) + kind.suffix)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "文件内容已变更，停止计算");
            }
            return bytes;
        } catch (IOException e) {
            throw new UncheckedIOException("无法读取文件", e);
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
