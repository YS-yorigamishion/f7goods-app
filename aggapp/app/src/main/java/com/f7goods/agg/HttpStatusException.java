package com.f7goods.agg;

/** 带 HTTP 状态码的请求失败，用户提示与 412 熔断都靠它拿到明确的错误码。 */
final class HttpStatusException extends Exception {
    final int status;

    HttpStatusException(int status, String detail) {
        super("HTTP " + status + (detail == null || detail.trim().isEmpty() ? "" : " " + detail));
        this.status = status;
    }
}
