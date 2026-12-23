package org.example.salesreportagent.dataset;

import org.example.salesreportagent.domain.SalesOrder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public final class OrderFixtures {
    private OrderFixtures() {}

    public static List<SalesOrder> sample() throws IOException {
        return new CsvOrderParser().parse(Files.readAllBytes(Path.of("docker/mysql/orders.csv")), Map.of()).orders();
    }
}
