package org.example.salesreportagent.agent;

import org.example.salesreportagent.domain.DatasetSnapshot;
import org.junit.jupiter.api.Test;
import org.springframework.ai.support.ToolCallbacks;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SchemaToolTests {

    @Test
    void invokesSpringAiCallbackWithSyntheticColumnsOnly() {
        var dataset = new DatasetSnapshot(98765, 54321, Path.of("private-orders.csv"),
                List.of(new DatasetSnapshot.Column("amount", "DECIMAL", DatasetSnapshot.Role.MEASURE)));
        var callbacks = ToolCallbacks.from(new SchemaTool(dataset));
        assertEquals(1, callbacks.length);
        assertEquals("inspectSchema", callbacks[0].getToolDefinition().name());
        String reply = callbacks[0].call("{}");
        assertTrue(reply.contains("amount") && reply.contains("DECIMAL") && reply.contains("MEASURE"));
        assertFalse(reply.contains("98765") || reply.contains("54321") || reply.contains("private-orders"));
    }
}
