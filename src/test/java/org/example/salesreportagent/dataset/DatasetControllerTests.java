package org.example.salesreportagent.dataset;

import org.example.salesreportagent.common.GlobalExceptionHandler;
import org.example.salesreportagent.dataset.persistence.DatasetMapper;
import org.example.salesreportagent.metric.MetricController;
import org.example.salesreportagent.session.SessionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "REPORT_DB_TEST", matches = "true")
@Transactional
class DatasetControllerTests {
    @TempDir static Path storage;

    @DynamicPropertySource
    static void configureStorage(DynamicPropertyRegistry registry) {
        registry.add("report.storage", () -> storage.toString());
    }

    @Autowired DatasetController controller;
    @Autowired MetricController metricController;
    @Autowired SessionService sessions;
    @Autowired DatasetService datasets;
    @Autowired DatasetMapper mapper;
    @Autowired ObjectMapper json;

    private MockMvc mvc;
    private long session;
    private String base;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(controller, metricController).setControllerAdvice(new GlobalExceptionHandler()).build();
        session = sessions.create("CSV 测试");
        base = "/api/sessions/" + session;
    }

    private MockMultipartFile file(byte[] content) {
        return new MockMultipartFile("file", "orders.csv", "text/csv", content);
    }

    private DatasetService.Preview upload(byte[] content) throws Exception {
        var result = mvc.perform(multipart(base + "/datasets").file(file(content)))
                .andExpect(status().isOk()).andReturn();
        return json.readValue(result.getResponse().getContentAsByteArray(), DatasetService.Preview.class);
    }

    @Test
    void confirmsSampleOnceAndReadsMetricsBackFromDisk() throws Exception {
        var preview = upload(Files.readAllBytes(Path.of("docker/mysql/orders.csv")));
        assertEquals(4216, preview.rowCount());
        assertEquals(4, preview.months().size());
        assertNull(mapper.findBySession(session));
        String path = base + "/datasets/" + preview.uploadId() + "/confirm";
        var result = mvc.perform(post(path)).andExpect(status().isOk()).andReturn();
        long id = Long.parseLong(result.getResponse().getContentAsString());
        assertEquals(id, datasets.load(session).id());
        assertEquals(4216, mapper.findBySession(session).getRowCount());
        mvc.perform(post(path)).andExpect(status().isOk()).andExpect(content().string(Long.toString(id)));
        String url = base + "/metrics/monthly";
        mvc.perform(get(url).param("month", "2026-11"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cells.sales.value").value(1486980))
                .andExpect(jsonPath("$.cells.orders.value").value(1005))
                .andExpect(jsonPath("$.cells.mom.value").value(25.80))
                .andExpect(jsonPath("$.cells.yoy.value").value(22.15));
        mvc.perform(get(url).param("month", "2026-11").param("channel", "APP"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cells.sales.value").value(822827))
                .andExpect(jsonPath("$.cells.mom.value").value(26.90))
                .andExpect(jsonPath("$.cells['previous.sales'].source.conditions.channel").value("APP"));
        mvc.perform(get(url).param("month", "2026-13")).andExpect(status().isBadRequest());
        mvc.perform(get(url).param("month", "2026-07")).andExpect(status().is(422));
        mvc.perform(multipart(base + "/datasets").file(file(new byte[1]))).andExpect(status().isConflict());

        Files.writeString(storage.resolve(datasets.load(session).filePath()), "[]");
        mvc.perform(get(url).param("month", "2026-11")).andExpect(status().isConflict());
    }

    @Test
    void ambiguousMappingRequiresConfirmationAndDropsIgnoredFields() throws Exception {
        var preview = upload(("订单号,下单日期,订单金额,销售金额,订单状态,手机号\n"
                + "0001,2026-11-01,100,40,已付,private-marker").getBytes(StandardCharsets.UTF_8));
        assertFalse(preview.issues().isEmpty());
        String url = base + "/datasets/" + preview.uploadId() + "/confirm";
        mvc.perform(post(url)).andExpect(status().is(422));
        assertNull(mapper.findBySession(session));
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content("{\"amount\":\"订单金额\"}"))
                .andExpect(status().isOk());
        var snapshot = datasets.load(session);
        assertFalse(Files.readString(storage.resolve(snapshot.filePath())).contains("private-marker"));
        assertEquals(4, snapshot.columns().size());
        mvc.perform(get(base + "/metrics/monthly").param("month", "2026-11"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cells.sales.value").value(100))
                .andExpect(jsonPath("$.missingDays.length()").value(29));
    }

    @Test
    void rejectsUploadsInAnotherSession() throws Exception {
        long other = sessions.create("另一个会话");
        var preview = upload("order_id,order_date,amount,status\n01,2026-11-02,1,paid".getBytes(StandardCharsets.UTF_8));
        mvc.perform(post("/api/sessions/{id}/datasets/{upload}/confirm", other, preview.uploadId()))
                .andExpect(status().isNotFound());
        assertNull(mapper.findBySession(other));
        assertNull(mapper.findBySession(session));
    }

    @Test
    void badInputsNeverCreateSnapshots() throws Exception {
        String url = base + "/datasets";
        mvc.perform(multipart(url)).andExpect(status().isBadRequest());
        mvc.perform(multipart(url).file(file(new byte[10 * 1024 * 1024 + 1]))).andExpect(status().is(413));
        mvc.perform(multipart(url).file(file("order_id,order_date,amount,status\nx,2026-11-01,,paid"
                        .getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().is(422)).andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("第 2 条记录")));
        assertNull(mapper.findBySession(session));
    }
}
