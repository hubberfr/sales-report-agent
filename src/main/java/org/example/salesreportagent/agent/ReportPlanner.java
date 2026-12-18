package org.example.salesreportagent.agent;

import org.example.salesreportagent.domain.ReportSpec;

import java.util.Set;

/** 后续由 Spring AI 实现。模型只接收脱敏意图、上版方案和当前可用的引用。 */
public interface ReportPlanner {

    /** 缺少配置或模型超时返回 Unavailable。方案或核验出错不能伪装成模型离线。 */
    Decision plan(Input input, ReportTools tools);

    record Input(String sanitizedIntent, ReportSpec previousSpec, Set<String> allowedRefs) {
        public Input {
            allowedRefs = Set.copyOf(allowedRefs);
        }
    }

    sealed interface Decision {}
    record Ready(ReportSpec spec) implements Decision {}
    record Clarify(String slot) implements Decision {}
    record Refuse() implements Decision {}
    record Unavailable() implements Decision {}
}
