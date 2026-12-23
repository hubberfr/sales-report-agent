package org.example.salesreportagent.report;

import org.example.salesreportagent.common.GlobalExceptionHandler;
import org.example.salesreportagent.dataset.DatasetService;
import org.example.salesreportagent.report.persistence.ReportMapper;
import org.example.salesreportagent.session.SessionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "REPORT_DB_TEST", matches = "true")
@Transactional
class ReportControllerTests {
    @TempDir
    static Path storage;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry properties) {
        properties.add("report.storage", () -> storage.toString());
    }

    @Autowired
    SessionService sessions;
    @Autowired
    DatasetService datasets;
    @Autowired
    ReportController controller;
    @Autowired
    ReportMapper mapper;

    private MockMvc mvc;
    private long id;
    private String base;

    @BeforeEach
    void setup() throws Exception {
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        id = sessions.create("月报联调");
        base = "/api/sessions/" + id + "/reports";
        try (var input = Files.newInputStream(Path.of("docker/mysql/orders.csv"))) {
            var preview = datasets.previewCsv(id, "orders.csv", input);
            datasets.confirm(id, preview.uploadId(), Map.of());
        }
    }

    @Test
    void prepareOnlyChecksAndPublishCreatesAnOfflineArtifact() throws Exception {
        mvc.perform(post(base + "/prepare").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"month":"2026-11","groupBy":"CATEGORY","chart":"BAR"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cells.sales.value").value(1486980))
                .andExpect(jsonPath("$.spec.chart").value("BAR"))
                .andExpect(jsonPath("$.trend.length()").value(30))
                .andExpect(jsonPath("$.groups[0].label").value("手机数码"))
                .andExpect(jsonPath("$.filePath").doesNotExist())
                .andExpect(jsonPath("$.version").doesNotExist());
        mvc.perform(post(base + "/prepare").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"month":"2026-11","sales":3000000}
                                """)).andExpect(status().isBadRequest());
        mvc.perform(post(base + "/prepare").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"month":"2026-08"}
                                """)).andExpect(status().is(422));
        mvc.perform(get(base)).andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get(base + "/1/artifact")).andExpect(status().isNotFound());

        mvc.perform(post(base).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"month":"2026-11","groupBy":"CATEGORY","chart":"LINE"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1));
        mvc.perform(get(base)).andExpect(jsonPath("$[0].version").value(1));
        mvc.perform(get(base + "/1")).andExpect(jsonPath("$.cells.orders.value").value(1005));
        mvc.perform(get(base + "/1/cells/previous.sales"))
                .andExpect(jsonPath("$.value").value(1182046));
        mvc.perform(get(base + "/1/artifact"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString("text/html")))
                .andExpect(content().string(containsString("1,486,980.00")))
                .andExpect(content().string(containsString("echarts")));

        long other = sessions.create("另一个任务");
        mvc.perform(get("/api/sessions/{id}/reports/1/artifact", other))
                .andExpect(status().isNotFound());
        Files.writeString(storage.resolve(mapper.find(id, 1).getFilePath()), "changed");
        mvc.perform(get(base + "/1/artifact")).andExpect(status().isConflict());
    }

    @Test
    void secondPublishGetsTheNextVersion() throws Exception {
        for (int expected = 1; expected <= 2; expected++) {
            mvc.perform(post(base).contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"month":"2026-11","chart":"NONE"}
                                    """))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.version").value(expected));
        }
        mvc.perform(get(base)).andExpect(jsonPath("$.length()").value(2));
    }
}
