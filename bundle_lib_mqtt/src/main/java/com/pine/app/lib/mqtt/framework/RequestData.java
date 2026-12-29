package com.pine.app.lib.mqtt.framework;

/**
 * MQTT 请求数据封装
 * <p>
 * 由 {@link MqttHelper} 在发送点对点、组播、广播请求时组包：
 * 携带基础参数（{@link BaseParams}）、请求时间戳及可选的业务请求数据，
 * JSON 序列化后作为 MQTT 消息体发布。
 * </p>
 *
 * @param <T> 请求业务数据类型
 */
public class RequestData<T> {
    /**
     * 基础参数，随每次请求一同上送，用于标识设备与客户端环境信息
     */
    private BaseParams baseParams;

    /**
     * 请求时间戳（毫秒），由 MqttHelper 在发送前刷新为当前时间
     */
    private long requestTime;

    /**
     * 请求业务数据（字段名为 mode，实际承载调用方传入的请求参数数据）
     */
    private T mode;

    /**
     * 私有构造函数，禁止直接 new，统一通过 {@link #build} 静态方法创建实例
     */
    private RequestData() {
    }

    /**
     * 构建携带业务数据的请求数据
     * <p>
     * 执行流程：
     * 1. 创建 RequestData 实例
     * 2. 依次赋值基础参数与业务数据
     * </p>
     *
     * @param mode       请求业务数据
     * @param baseParams 基础参数
     * @param <T>        请求业务数据类型
     * @return 构建完成的 RequestData 实例
     */
    public static <T> RequestData build(T mode, BaseParams baseParams) {
        RequestData<T> entity = new RequestData<>();
        entity.baseParams = baseParams;
        entity.mode = mode;
        return entity;
    }

    /**
     * 构建仅携带基础参数、无业务数据的请求数据
     *
     * @param baseParams 基础参数
     * @return 构建完成的 RequestData 实例
     */
    public static RequestData build(BaseParams baseParams) {
        RequestData entity = new RequestData<>();
        entity.baseParams = baseParams;
        return entity;
    }

    public BaseParams getBaseParams() {
        return baseParams;
    }

    public void setBaseParams(BaseParams baseParams) {
        this.baseParams = baseParams;
    }

    public T getMode() {
        return mode;
    }

    public void setMode(T mode) {
        this.mode = mode;
    }

    public long getRequestTime() {
        return requestTime;
    }

    public void setRequestTime(long requestTime) {
        this.requestTime = requestTime;
    }

    @Override
    public String toString() {
        return "RequestData{" +
                "baseParams=" + baseParams +
                ", requestTime=" + requestTime +
                ", mode=" + mode +
                '}';
    }
}
