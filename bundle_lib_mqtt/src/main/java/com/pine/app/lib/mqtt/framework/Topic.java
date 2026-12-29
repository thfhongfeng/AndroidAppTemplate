package com.pine.app.lib.mqtt.framework;

import android.text.TextUtils;

/**
 * MQTT 主题信息，描述消息的路由与阶段信息。
 * <p>
 * 由 {@link ITopicRule} 的实现类按主题规则解析生成（默认实现见 {@link DefaultTopicRule}），
 * 包含头标识、发送者、接收者、阶段（request/reply）、动作标识等字段，
 * 支持点对点、组播、广播三种通信方式。
 * </p>
 */
public class Topic {
    /**
     * 主题类型-请求（包括被动请求和主动请求）
     */
    public static String STEP_REQUEST = "request";
    /**
     * 主题类型-回复（对请求的回复）（请求不一定需要回复，看具体功能）
     */
    public static String STEP_REPLY = "reply";

    /**
     * 头标识
     */
    public String head;
    /**
     * 是否为组类型消息，为 true 时接收者为 group，
     * 此时 receiverFlag 为空表示广播，非空表示组播组标识
     */
    public boolean isGroup;
    /**
     * 接收者枚举名（见 {@link SubjectEnum}）
     */
    public String receiver;
    /**
     * 接收者自定义标识；isGroup 为 true 时表示组标识，为空表示广播
     */
    public String receiverFlag;
    /**
     * 发送者枚举名（见 {@link SubjectEnum}）
     */
    public String sender;
    /**
     * 发送者自定义标识
     */
    public String senderFlag;
    /**
     * 主题阶段，取值见 {@link #STEP_REQUEST}、{@link #STEP_REPLY}
     */
    public String step;
    /**
     * 具体动作标识
     */
    public String action;

    /**
     * 预留数据字段1
     */
    public String reserved1;
    /**
     * 预留数据字段2
     */
    public String reserved2;
    /**
     * 预留数据字段3
     */
    public String reserved3;

    /**
     * 主题是否有效，解析成功且符合主题规则时为 true
     */
    public boolean isValid;

    /**
     * 判断是否为广播主题
     * <p>
     * 组类型消息且组标识为空时，所有客户端均可接收。
     * </p>
     *
     * @return 为广播主题返回 true，否则返回 false
     */
    public boolean isBroadcast() {
        return isGroup && TextUtils.isEmpty(receiverFlag);
    }

    /**
     * 判断是否为组播主题
     * <p>
     * 组类型消息且组标识非空时，仅发往指定分组。
     * </p>
     *
     * @return 为组播主题返回 true，否则返回 false
     */
    public boolean isGroup() {
        return isGroup && !TextUtils.isEmpty(receiverFlag);
    }

    /**
     * 判断消息是否来自服务端
     *
     * @return 发送者为服务端（{@link SubjectEnum#SERVER}）返回 true，否则返回 false
     */
    public boolean isFromServer() {
        return SubjectEnum.SERVER.getContent().equals(sender);
    }

    /**
     * 判断消息是否来自 Web 端
     *
     * @return 发送者为 Web 端（{@link SubjectEnum#WEB}）返回 true，否则返回 false
     */
    public boolean isFromWeb() {
        return SubjectEnum.WEB.getContent().equals(sender);
    }

    /**
     * 判断消息是否来自手机端
     *
     * @return 发送者为手机端（{@link SubjectEnum#PHONE}）返回 true，否则返回 false
     */
    public boolean isFromPhone() {
        return SubjectEnum.PHONE.getContent().equals(sender);
    }

    /**
     * 判断是否为请求主题
     *
     * @return 阶段为 {@link #STEP_REQUEST} 时返回 true，否则返回 false
     */
    public boolean isRequestTopic() {
        return STEP_REQUEST.equals(step);
    }

    /**
     * 判断是否为回复主题
     *
     * @return 阶段为 {@link #STEP_REPLY} 时返回 true，否则返回 false
     */
    public boolean isReplyTopic() {
        return STEP_REPLY.equals(step);
    }

    /**
     * 判断指定动作是否与当前主题的动作一致
     *
     * @param action 待比对的动作标识
     * @return 动作标识非空且与当前主题 action 相同时返回 true，否则返回 false
     */
    public boolean isAction(String action) {
        return !TextUtils.isEmpty(action) && TextUtils.equals(action, this.action);
    }

    @Override
    public String toString() {
        return "ScTopic{" +
                "head='" + head + '\'' +
                ", isGroup=" + isGroup +
                ", receiver='" + receiver + '\'' +
                ", receiverFlag='" + receiverFlag + '\'' +
                ", sender='" + sender + '\'' +
                ", senderFlag='" + senderFlag + '\'' +
                ", step='" + step + '\'' +
                ", action='" + action + '\'' +
                ", reserved1='" + reserved1 + '\'' +
                ", reserved2='" + reserved2 + '\'' +
                ", reserved3='" + reserved3 + '\'' +
                ", isValid=" + isValid +
                '}';
    }

    /**
     * 主体枚举（发送者和接收者）
     * <p>
     * 每个枚举项对应主题段中使用的枚举名，点对点消息的发送者/接收者段均由
     * "枚举名_自定义标识" 组成。
     * </p>
     */
    public enum SubjectEnum {
        /**
         * 默认主体
         */
        DEFAULT("default"),
        /**
         * 服务端
         */
        SERVER("server"),
        /**
         * Web 端
         */
        WEB("web"),
        /**
         * 手机端
         */
        PHONE("phone");
        /**
         * 枚举项对应的字符串内容
         */
        private final String content;

        /**
         * 构造主体枚举
         *
         * @param content 枚举项对应的字符串内容
         */
        SubjectEnum(String content) {
            this.content = content;
        }

        /**
         * 获取枚举项对应的字符串内容
         *
         * @return 字符串内容
         */
        public String getContent() {
            return content;
        }
    }
}
