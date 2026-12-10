package com.f7goods.agg;

/** 在飞请求被用户操作 / 超时 / 412 熔断主动取消时抛出，不当作网络错误展示。 */
final class LoadCancelledException extends Exception {
    LoadCancelledException() {
        super("cancelled");
    }
}
