package org.example.salesreportagent.service;

import org.example.salesreportagent.domain.ReportContext;
import org.example.salesreportagent.domain.ReportSpec;

/** 第一关。检查字段与指标白名单、引用归属、排名范围和相对上版的修改，失败时停止计算。 */
public interface SpecValidator {

    boolean isValid(ReportContext context, ReportSpec spec);
}
