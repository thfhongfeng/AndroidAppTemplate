package com.pine.app.lib.mqtt.framework;

import android.text.TextUtils;

import java.io.Serializable;
import java.util.Arrays;

/**
 * MQTT 订阅信息封装类，用于批量描述多个订阅主题及其对应的 QoS 等级。
 * <p>
 * 主题数组与 QoS 数组按下标一一对应，两个数组必须同时有效且长度一致。
 * </p>
 */
public class SubscribeInfo implements Serializable {
    /** 订阅的主题列表 */
    public String[] topics;
    /** 与 topics 下标一一对应的 QoS 等级列表 */
    public int[] qos;

    /**
     * 校验订阅信息是否有效。
     * 1. topics 非空且至少包含一个主题；
     * 2. qos 非空；
     * 3. topics 与 qos 长度一致，确保每个主题都有对应的 QoS 等级。
     *
     * @return 订阅信息有效返回 true，否则返回 false
     */
    public boolean isValid() {
        return topics != null && topics.length > 0 && qos != null && topics.length == qos.length;
    }

    @Override
    public String toString() {
        return "SubscribeInfo{" +
                "topics=" + Arrays.toString(topics) +
                ", qos=" + Arrays.toString(qos) +
                '}';
    }

    /**
     * 单个订阅项封装类，描述单个订阅主题及其 QoS 等级。
     */
    public static class SubscribeItem implements Serializable {
        /** 订阅的主题 */
        public String topic;
        /** 订阅的 QoS 等级 */
        public int qos;

        /**
         * 构造订阅项。
         *
         * @param topic 订阅的主题
         * @param qos   订阅的 QoS 等级
         */
        public SubscribeItem(String topic, int qos) {
            this.topic = topic;
            this.qos = qos;
        }

        /**
         * 校验单个订阅项是否有效。
         * 1. topic 非空字符串；
         * 2. qos 不小于 0。
         *
         * @return 订阅项有效返回 true，否则返回 false
         */
        public boolean isValid() {
            return !TextUtils.isEmpty(topic) && qos >= 0;
        }
        
        @Override
        public String toString() {
            return "SubscribeInfo{" +
                    "topic='" + topic + '\'' +
                    ", qos=" + qos +
                    '}';
        }
    }
}
