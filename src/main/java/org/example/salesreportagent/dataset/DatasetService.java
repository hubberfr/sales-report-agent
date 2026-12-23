package org.example.salesreportagent.dataset;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.RequiredArgsConstructor;
import org.example.salesreportagent.dataset.persistence.DatasetEntity;
import org.example.salesreportagent.dataset.persistence.DatasetMapper;
import org.example.salesreportagent.dataset.persistence.OrderSnapshotStore;
import org.example.salesreportagent.domain.DatasetSnapshot;
import org.example.salesreportagent.domain.ReportSpec.Dimension;
import org.example.salesreportagent.session.SessionService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.time.YearMonth;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DatasetService {
    /** 仅供界面确认映射。错误需指出列名或记录号，不得静默跳过错误行。 */
    public record Preview(String uploadId, List<String> headers, Map<String, String> suggestedMapping,
                          List<String> issues, int rowCount, List<String> months,
                          Map<String, Integer> blankDimensions) {}

    private static final int MAX_BYTES = 10 * 1024 * 1024;

    public record Current(long datasetId, String sourceName, int rowCount, List<String> months,
                          Map<Dimension, List<String>> options) {}

    /** 为重新打开的会话恢复表单选项。具体取值只返回本地界面，不返回订单或路径。 */
    public Current current(long sessionId) {
        DatasetEntity entity = requireDataset(sessionId);
        DatasetSnapshot snapshot = snapshot(entity, json.readValue(entity.getSchemaJson(), Schema.class));
        var orders = store.read(snapshot);
        var options = new java.util.EnumMap<Dimension, List<String>>(Dimension.class);
        for (var dim : Dimension.values()) {
            if (snapshot.columns().stream().anyMatch(col -> col.code().equalsIgnoreCase(dim.name()))) {
                options.put(dim, orders.stream().map(o -> o.dimension(dim)).distinct().sorted().toList());
            }
        }
        return new Current(snapshot.id(), entity.getSourceName(), orders.size(),
                orders.stream().map(o -> YearMonth.from(o.orderDate()).toString()).distinct().sorted().toList(),
                options);
    }
    private final DatasetMapper datasets;
    private final SessionService sessions;
    private final CsvOrderParser parser;
    private final OrderSnapshotStore store;
    private final ObjectMapper json;

    private record Pending(long sessionId, String fileName, byte[] content) {}
    private record Schema(String uploadId, Map<String, String> mapping) {}

    // 原文件只在等待用户确认时短暂保留，已确认的快照不依赖进程内缓存。
    private final Cache<String, Pending> pending = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(15))
            .maximumWeight(32L * 1024 * 1024)
            .weigher((String id, Pending upload) -> Math.max(1024, upload.content().length))
            .build();

    public Preview previewCsv(long sessionId, String fileName, InputStream csv) {
        sessions.requireSession(sessionId);
        if (datasets.findBySession(sessionId) != null) throw alreadyConfirmed();
        String name = fileName == null ? "" : fileName.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).strip();
        if (!name.toLowerCase(Locale.ROOT).endsWith(".csv") || name.length() > 255) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请上传文件名不超过 255 字符的 CSV");
        }
        byte[] bytes;
        try {
            bytes = csv.readNBytes(MAX_BYTES + 1);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无法读取上传文件");
        }
        if (bytes.length > MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "文件超过 10 MB 上限");
        }
        var parsed = parser.parse(bytes, Map.of());
        var months = parsed.orders().stream().map(o -> YearMonth.from(o.orderDate()).toString())
                .distinct().sorted().toList();
        String id = UUID.randomUUID().toString();
        pending.put(id, new Pending(sessionId, name, bytes));
        return new Preview(id, parsed.headers(), parsed.mapping(), parsed.issues(), parsed.count(), months,
                parsed.blankDimensions());
    }

    @Transactional
    public DatasetSnapshot confirm(long sessionId, String uploadId, Map<String, String> mapping) {
        sessions.requireSession(sessionId);
        DatasetEntity existing = datasets.findBySession(sessionId);
        if (existing != null) {
            var schema = json.readValue(existing.getSchemaJson(), Schema.class);
            if (schema.uploadId().equals(uploadId) && schema.mapping().entrySet().containsAll(mapping.entrySet())) {
                return snapshot(existing, schema);
            }
            throw alreadyConfirmed();
        }
        Pending upload = pending.getIfPresent(uploadId);
        if (upload == null || upload.sessionId() != sessionId) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到当前任务的上传记录或预览已过期");
        }
        var parsed = parser.parse(upload.content(), mapping);
        if (!parsed.issues().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.valueOf(422), String.join("。", parsed.issues()));
        }
        Schema schema = new Schema(uploadId, parsed.mapping());
        var entity = new DatasetEntity();
        entity.setSessionId(sessionId);
        entity.setSourceType("CSV");
        entity.setSourceName(upload.fileName());
        entity.setSchemaJson(json.writeValueAsString(schema));
        entity.setRowCount(parsed.count());
        entity.setFilePath(store.save(sessionId, parsed.orders()));
        try {
            datasets.insert(entity);
        } catch (DuplicateKeyException e) {
            throw alreadyConfirmed();
        }
        sessions.touch(sessionId);
        pending.invalidate(uploadId);
        return snapshot(entity, schema);
    }

    public DatasetSnapshot load(long sessionId) {
        var entity = requireDataset(sessionId);
        return snapshot(entity, json.readValue(entity.getSchemaJson(), Schema.class));
    }

    private DatasetEntity requireDataset(long sessionId) {
        var entity = datasets.findBySession(sessionId);
        if (entity == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "当前任务没有已确认的数据集");
        return entity;
    }

    private DatasetSnapshot snapshot(DatasetEntity entity, Schema schema) {
        return new DatasetSnapshot(entity.getId(), entity.getSessionId(), Path.of(entity.getFilePath()),
                CsvOrderParser.columns(schema.mapping()));
    }

    private ResponseStatusException alreadyConfirmed() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "此任务已绑定快照，更换文件请新建任务");
    }
}
