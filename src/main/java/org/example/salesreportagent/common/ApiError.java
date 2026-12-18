package org.example.salesreportagent.common;

/** 统一错误响应，前端只依赖 status 和 message，不暴露堆栈或内部异常类型。 */
public record ApiError(int status, String message) {
}
