package com.pine.app.lib.mqtt.framework.listener;

import com.pine.app.lib.mqtt.framework.Topic;

/**
 * MQTT 消息监听记录，封装单次注册的监听信息。
 * <p>
 * 由 {@link com.pine.app.lib.mqtt.framework.MqttHelper} 在注册监听时创建，
 * 以 action 为一级 key、tag 为二级 key 存入监听表；
 * 收到匹配消息时按记录中的监听器进行回调，并根据 persist 决定是否移除。
 * </p>
 */
public class MqttListener {
    /**
     * 监听标识，同一 action 下作为二级 key，相同 tag 重复注册会覆盖原有监听
     */
    public String tag;
    /**
     * 是否持久监听：true-持久保留；false-仅生效一次（收到一条消息后自动移除）
     */
    public boolean persist;
    /**
     * 消息监听器回调，收到匹配 action 的请求消息时被调用
     */
    public IMqttListener listener;
    /**
     * 注册时间戳（毫秒）
     */
    public long regTime;

    /**
     * 构造消息监听记录
     *
     * @param tag      监听标识
     * @param listener 消息监听器回调
     * @param regTime  注册时间戳（毫秒）
     */
    public MqttListener(String tag, IMqttListener listener, long regTime) {
        this.tag = tag;
        this.listener = listener;
        this.regTime = regTime;
    }

    /**
     * 消息监听回调接口
     *
     * @param <T> 回调数据类型，当前监听表回调时实际传入 String（请求消息的 mode）
     */
    public interface IMqttListener<T> {
        /**
         * 收到匹配主题的消息时回调
         *
         * @param topic 解析后的消息主题，包含 action、发送者、接收者等信息
         * @param data  消息数据
         */
        void onReceive(Topic topic, T data);
    }
}
