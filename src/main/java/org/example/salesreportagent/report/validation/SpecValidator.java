package org.example.salesreportagent.report.validation;

import org.example.salesreportagent.domain.ReportContext;
import org.example.salesreportagent.domain.ReportSpec;
import org.springframework.stereotype.Component;

import java.time.YearMonth;
import java.util.Set;

/** 目前只支持销售月报。未实现的排名、周报与经营分析不能静默退回月报。 */
@Component
public class SpecValidator {
    public boolean isValid(ReportContext context, ReportSpec spec) {
        if (spec == null || spec.template() != ReportSpec.Template.MONTHLY || spec.periodRef() == null
                || spec.chart() == null || spec.topN() != null || spec.metrics().isEmpty()
                || spec.metrics().contains(ReportSpec.Metric.SALES_DELTA)
                || spec.sections().contains(ReportSpec.Section.RANKING)
                || spec.sections().contains(ReportSpec.Section.CHANGES)
                || !spec.sections().contains(ReportSpec.Section.SOURCES)) return false;
        var period = context.periods().get(spec.periodRef());
        if (period == null || period.start().getDayOfMonth() != 1
                || !YearMonth.from(period.start()).atEndOfMonth().equals(period.end())) return false;

        var columns = context.snapshot().columns().stream().map(c -> c.code()).toList();
        if (!columns.containsAll(Set.of("order_id", "order_date", "amount", "status"))) return false;
        if (spec.groupBy() != null && !columns.contains(spec.groupBy().name().toLowerCase(java.util.Locale.ROOT))) {
            return false;
        }
        if (spec.groupBy() == null && (spec.sections().contains(ReportSpec.Section.BREAKDOWN)
                || spec.metrics().contains(ReportSpec.Metric.SHARE))) return false;
        return spec.filters().entrySet().stream().allMatch(entry -> {
            var value = context.filterValues().get(entry.getValue());
            return value != null && value.dimension() == entry.getKey()
                    && value.value() != null && !value.value().isBlank()
                    && columns.contains(entry.getKey().name().toLowerCase(java.util.Locale.ROOT));
        });
    }
}
