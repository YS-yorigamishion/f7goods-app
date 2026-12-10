package com.f7goods.agg;

/**
 * B 站风控 412：HTTP 412 或接口返回 code=-412。
 * 单独成类型，方便上层立即熔断进入冷却，而不是当成普通网络错误重试。
 */
final class Bili412Exception extends Exception {
    Bili412Exception(String detail) {
        super(detail == null || detail.trim().isEmpty() ? "B 站风控 412" : detail);
    }
}
