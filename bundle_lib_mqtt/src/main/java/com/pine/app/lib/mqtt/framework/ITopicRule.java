package com.pine.app.lib.mqtt.framework;

/**
 * MQTT 主题规则接口，定义主题（Topic）的解析、订阅与构建规则。
 * <p>
 * 主题由头标识、接收者、发送者、阶段（request/reply）、动作标识等段组成，
 * 支持点对点、组播、广播三种通信方式；默认实现见 {@link DefaultTopicRule}。
 * </p>
 */
public interface ITopicRule {
    /**
     * 获取消息动作接收者对象，该对象中带有 {@link AcceptAction} 注解的方法
     * 会被扫描注册为对应动作的处理入口。
     *
     * @return 动作接收者对象实例
     */
    Object getActionAcceptor();

    /**
     * 解析接收到的完整主题字符串，按主题规则提取头标识、接收者、发送者、
     * 阶段、动作等字段并封装为 {@link Topic} 对象。
     *
     * @param topicHead 主题头标识
     * @param topicStr  原始主题字符串
     * @return 解析出的 Topic 对象；主题为空或不符合规则时返回 null
     */
    Topic parseTopic(String topicHead, String topicStr);

    /**
     * 构建当前客户端订阅自身点对点消息的订阅主题（MQTT 通配符格式），
     * 用于接收发往本端的消息。
     *
     * @param topicHead 主题头标识
     * @param mySubject 本端主体枚举名
     * @param myId      本端自定义标识
     * @return 订阅主题字符串
     */
    String subscribeTopicForMe(String topicHead, String mySubject, String myId);

    /**
     * 构建广播订阅主题，用于接收组标识为空的所有广播消息。
     *
     * @param topicHead 主题头标识
     * @return 广播订阅主题字符串
     */
    String subscribeBroadcast(String topicHead);

    /**
     * 构建组播订阅主题，用于接收发往指定分组的组播消息。
     *
     * @param topicHead 主题头标识
     * @param group     组标识
     * @return 组播订阅主题字符串
     */
    String subscribeGroup(String topicHead, String group);

    /**
     * 构建点对点请求主题，发送方为本端，接收方为指定的目标主体。
     *
     * @param topicHead       主题头标识
     * @param mySubject       本端主体枚举名
     * @param myId            本端自定义标识
     * @param action          具体动作标识
     * @param requestReceiver 接收者主体枚举名
     * @param receiverFlag    接收者自定义标识
     * @return 点对点请求主题字符串
     */
    String buildTopicRequest(String topicHead, String mySubject, String myId,
                             String action, String requestReceiver, String receiverFlag);

    /**
     * 构建广播请求主题（组标识为空），所有客户端均可接收。
     *
     * @param topicHead 主题头标识
     * @param mySubject 本端主体枚举名
     * @param myId      本端自定义标识
     * @param action    具体动作标识
     * @return 广播请求主题字符串
     */
    String buildBroadcastRequest(String topicHead, String mySubject, String myId, String action);

    /**
     * 构建组播请求主题，发送至指定分组。
     *
     * @param topicHead 主题头标识
     * @param mySubject 本端主体枚举名
     * @param myId      本端自定义标识
     * @param group     组标识
     * @param action    具体动作标识
     * @return 组播请求主题字符串
     */
    String buildGroupRequest(String topicHead, String mySubject, String myId,
                             String group, String action);

    /**
     * 根据收到的请求主题构建应答主题，接收者/发送者角色互换、阶段置为 reply，
     * 并沿用原主题的动作标识。
     *
     * @param topic     收到的请求对应的 Topic
     * @param mySubject 本端主体枚举名
     * @param myId      本端自定义标识
     * @return 应答主题字符串
     */
    String toReplyTopic(Topic topic, String mySubject, String myId);
}
