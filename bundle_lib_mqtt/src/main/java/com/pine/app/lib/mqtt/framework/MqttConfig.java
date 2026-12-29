package com.pine.app.lib.mqtt.framework;

import android.text.TextUtils;

import androidx.annotation.NonNull;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * MQTT 客户端连接与订阅配置
 * <p>
 * 描述 MQTT 服务端连接参数（地址、账号、保活间隔、连接超时）以及客户端需要订阅的主题范围
 * （广播、组播、本端点对点），并可通过 {@link #getSubscribeTopics(ITopicRule)}
 * 按主题规则生成最终的订阅信息。
 * </p>
 */
public class MqttConfig implements Serializable {
    /**
     * MQTT 服务端地址，如 tcp:mqtt.minicreate.com:1883
     */
    private String host;

    /**
     * 主题头标识，拼接各类主题时的第一段路径，如 aics_mrt
     */
    private String topicHead;

    /**
     * 本端主体枚举名（见 {@link Topic.SubjectEnum}），与 myId 共同组成本端标识
     */
    private String mySubject;
    /**
     * 本端自定义标识，通常为设备唯一编号
     */
    private String myId;

    /**
     * MQTT 连接用户名
     */
    private String username;
    /**
     * MQTT 连接密码
     */
    private String pwd;
    /**
     * 心跳保活间隔，单位：秒
     */
    private int keepAliveInterval = 60;
    /**
     * 连接超时时间，单位：秒
     */
    private int connectionTimeout = 30;
    /**
     * 订阅的广播消息 QoS，-1 表示不订阅广播
     */
    private int subscribeBroadcastQos = -1;
    /**
     * 订阅的组播列表（SubscribeInfo.SubscribeItem），null 表示不订阅组播
     */
    private List<SubscribeInfo.SubscribeItem> subscribeGroupList;
    /**
     * 订阅接收者为本端（${mySubject}_${myId}）的点对点消息 QoS，-1 表示不订阅
     */
    private int subscribeMyQos;

    /**
     * 随请求/应答上送的基础参数
     */
    private BaseParams baseParams;

    /**
     * 校验配置是否完整可用
     * <p>
     * 要求 host、topicHead、mySubject、myId、username、pwd 均非空。
     * </p>
     *
     * @return true 表示配置完整可用；false 表示存在必填项缺失
     */
    public boolean isValid() {
        return !TextUtils.isEmpty(host) && !TextUtils.isEmpty(topicHead)
                && !TextUtils.isEmpty(mySubject) && !TextUtils.isEmpty(myId)
                && !TextUtils.isEmpty(username) && !TextUtils.isEmpty(pwd);
    }

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public String getTopicHead() {
        return topicHead;
    }

    public void setTopicHead(String topicHead) {
        this.topicHead = topicHead;
    }

    public String getMySubject() {
        return mySubject;
    }

    public void setMySubject(String mySubject) {
        this.mySubject = mySubject;
    }

    public String getMyId() {
        return myId;
    }

    public void setMyId(String myId) {
        this.myId = myId;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPwd() {
        return pwd;
    }

    public void setPwd(String pwd) {
        this.pwd = pwd;
    }

    public int getKeepAliveInterval() {
        return keepAliveInterval;
    }

    public void setKeepAliveInterval(int keepAliveInterval) {
        this.keepAliveInterval = keepAliveInterval;
    }

    public int getConnectionTimeout() {
        return connectionTimeout;
    }

    public void setConnectionTimeout(int connectionTimeout) {
        this.connectionTimeout = connectionTimeout;
    }

    public int getSubscribeBroadcastQos() {
        return subscribeBroadcastQos;
    }

    public void setSubscribeBroadcastQos(int subscribeBroadcastQos) {
        this.subscribeBroadcastQos = subscribeBroadcastQos;
    }

    public List<SubscribeInfo.SubscribeItem> getSubscribeGroupList() {
        return subscribeGroupList;
    }

    public void setSubscribeGroupList(List<SubscribeInfo.SubscribeItem> subscribeGroupList) {
        this.subscribeGroupList = subscribeGroupList;
    }

    public int getSubscribeMyQos() {
        return subscribeMyQos;
    }

    public void setSubscribeMyQos(int subscribeMyQos) {
        this.subscribeMyQos = subscribeMyQos;
    }

    public BaseParams getBaseParams() {
        return baseParams;
    }

    public void setBaseParams(BaseParams baseParams) {
        this.baseParams = baseParams;
    }

    /**
     * 根据主题规则生成当前客户端需要订阅的主题及对应 QoS 列表
     * <p>
     * 按以下顺序收集订阅项：
     * 1. 广播订阅：subscribeBroadcastQos > -1 时，加入广播主题；
     * 2. 组播订阅：遍历 subscribeGroupList，跳过无效项后按组标识加入组播主题；
     * 3. 本端点对点订阅：subscribeMyQos > -1 时，加入接收者为本端的主题。
     * </p>
     *
     * @param rule 主题规则，用于按规则拼接各类型订阅主题
     * @return 封装了订阅主题数组与对应 QoS 数组的 SubscribeInfo 对象
     */
    public SubscribeInfo getSubscribeTopics(@NonNull ITopicRule rule) {
        List<String> topics = new ArrayList<>();
        List<Integer> qos = new ArrayList<>();
        // 1. 广播订阅：subscribeBroadcastQos > -1 时加入广播主题
        if (subscribeBroadcastQos > -1) {
            String topic = rule.subscribeBroadcast(topicHead);
            if (!TextUtils.isEmpty(topic)) {
                topics.add(topic);
                qos.add(subscribeBroadcastQos);
            }
        }
        // 2. 组播订阅：遍历组播列表，跳过无效项后按组标识生成主题
        if (subscribeGroupList != null) {
            for (SubscribeInfo.SubscribeItem item : subscribeGroupList) {
                if (item != null && item.isValid()) {
                    String topic = rule.subscribeGroup(topicHead, item.topic);
                    if (!TextUtils.isEmpty(topic)) {
                        topics.add(topic);
                        qos.add(item.qos);
                    }
                }
            }
        }
        // 3. 本端点对点订阅：subscribeMyQos > -1 时加入接收者为本端的主题
        if (subscribeMyQos > -1) {
            String topic = rule.subscribeTopicForMe(topicHead, mySubject, myId);
            if (!TextUtils.isEmpty(topic)) {
                topics.add(topic);
                qos.add(subscribeMyQos);
            }
        }
        SubscribeInfo subscribeInfo = new SubscribeInfo();
        subscribeInfo.topics = topics.toArray(new String[0]);
        int[] qosArr = new int[qos.size()];
        for (int i = 0; i < qos.size(); i++) {
            qosArr[i] = qos.get(i);
        }
        subscribeInfo.qos = qosArr;
        return subscribeInfo;
    }

    @Override
    public String toString() {
        return "MqttConfig{" +
                "host='" + host + '\'' +
                ", topicHead='" + topicHead + '\'' +
                ", mySubject='" + mySubject + '\'' +
                ", myId='" + myId + '\'' +
                ", username='" + username + '\'' +
                ", pwd='" + pwd + '\'' +
                ", keepAliveInterval=" + keepAliveInterval +
                ", connectionTimeout=" + connectionTimeout +
                ", subscribeBroadcastQos=" + subscribeBroadcastQos +
                ", subscribeGroupList=" + subscribeGroupList +
                ", subscribeMyQos=" + subscribeMyQos +
                ", baseParams=" + baseParams +
                '}';
    }
}
