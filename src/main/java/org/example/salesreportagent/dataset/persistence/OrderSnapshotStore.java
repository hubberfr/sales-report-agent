package org.example.salesreportagent.dataset.persistence;

import lombok.RequiredArgsConstructor;
import org.example.salesreportagent.common.LocalFileStore;
import org.example.salesreportagent.domain.DatasetSnapshot;
import org.example.salesreportagent.domain.SalesOrder;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.example.salesreportagent.common.LocalFileStore.Kind.SNAPSHOT;

@Component
@RequiredArgsConstructor
public class OrderSnapshotStore {
    private final LocalFileStore files;
    private final ObjectMapper json;

    public String save(long sessionId, List<SalesOrder> orders) {
        return files.save(SNAPSHOT, sessionId, json.writeValueAsBytes(orders));
    }

    public List<SalesOrder> read(DatasetSnapshot snapshot) {
        byte[] bytes = files.read(SNAPSHOT, snapshot.sessionId(), snapshot.filePath());
        return List.of(json.readValue(bytes, SalesOrder[].class));
    }
}
