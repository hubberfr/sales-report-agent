package org.example.salesreportagent.report;

import org.example.salesreportagent.domain.ReportSpec;
import org.example.salesreportagent.report.model.PreparedReport;
import org.example.salesreportagent.report.render.ReportRenderer;
import org.example.salesreportagent.report.validation.ReportOutputVerifier;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ReportServiceTests {
    private final ReportPreparationService preparation = mock(ReportPreparationService.class);
    private final ReportRenderer renderer = mock(ReportRenderer.class);
    private final ReportOutputVerifier verifier = mock(ReportOutputVerifier.class);
    private final ReportArchiveService archive = mock(ReportArchiveService.class);
    private final ReportService service = new ReportService(preparation, renderer, verifier, archive);

    private final MonthlyRequest request = new MonthlyRequest(
            YearMonth.of(2026, 11), null, null, null, null, null, false);
    private final ReportSpec spec = new ReportSpec(ReportSpec.Template.MONTHLY, "P", Map.of(),
            List.of(ReportSpec.Metric.VALID_SALES), null, List.of(ReportSpec.Section.SOURCES),
            ReportSpec.Chart.NONE, null);
    private final PreparedReport data = new PreparedReport(1, YearMonth.of(2026, 11), Map.of(),
            spec, false, List.of("sales"), List.of(), List.of(), Map.of());

    @Test
    void publishesOnlyAfterOutputVerificationPasses() {
        when(preparation.monthly(42, request)).thenReturn(data);
        when(renderer.renderHtml(data)).thenReturn("<html>ok</html>");
        when(verifier.verify(data, "<html>ok</html>", false)).thenReturn(List.of());
        when(archive.publish(42, data, "<html>ok</html>")).thenReturn(1);

        assertEquals(new ReportService.Published(1), service.publishMonthly(42, request));

        var order = inOrder(preparation, renderer, verifier, archive);
        order.verify(preparation).monthly(42, request);
        order.verify(renderer).renderHtml(data);
        order.verify(verifier).verify(data, "<html>ok</html>", false);
        order.verify(archive).publish(42, data, "<html>ok</html>");
    }

    @Test
    void blocksPublishWhenOutputHasProblems() {
        when(preparation.monthly(42, request)).thenReturn(data);
        when(renderer.renderHtml(data)).thenReturn("<html>bad</html>");
        when(verifier.verify(data, "<html>bad</html>", false))
                .thenReturn(List.of("页面出现未登记数字：3000000"));

        var error = assertThrows(ResponseStatusException.class,
                () -> service.publishMonthly(42, request));

        assertEquals(HttpStatus.valueOf(422), error.getStatusCode());
        assertTrue(error.getReason().contains("3000000"));
        verifyNoInteractions(archive);
    }
}
