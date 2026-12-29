package com.pine.app.lib.mqtt.framework.listener;

import android.text.TextUtils;

/**
 * MQTT 应答回调记录，封装单次请求的应答等待信息。
 * <p>
 * 由 {@link com.pine.app.lib.mqtt.framework.MqttHelper} 在登记应答回调时创建，
 * 以 action 为一级 key、tag 为二级 key 存入应答回调表；
 * 收到匹配的应答消息时取出并按应答结果回调 onReply 或 onFail，
 * 超时未应答则由超时检测任务触发 onFail({@link #ERR_TIMEOUT})。
 * </p>
 */
public class MqttRespond {
    /**
     * 应答成功
     */
    public static int SUCCESS = 0;

    /**
     * 未知错误
     */
    public static int ERR_UNKNOWN = 1;
    /**
     * 参数非法
     */
    public static int ERR_PARAM_ILLEGAL = 2;
    /**
     * 无网络
     */
    public static int ERR_NO_NET = 3;
    /**
     * 业务处理失败
     */
    public static int ERR_BUSINESS = 4;

    /**
     * 客户标识不正确
     */
    public static int ERR_INCORRECT_CUSTOMER = 5;

    /**
     * MQTT 服务未初始化
     */
    public static int ERR_MQTT_SERVER_NOT_INIT = 11;
    /**
     * MQTT 尚未准备就绪（已初始化但未连接或未完成准备）
     */
    public static int ERR_MQTT_NOT_PREPARED = 12;

    /**
     * 应答超时
     */
    public static int ERR_TIMEOUT = 100;

    /**
     * 请求动作标识，同一 action 下作为一级 key 匹配应答
     */
    public String action;
    /**
     * 请求标识，同一 action 下作为二级 key，相同 tag 重复登记会覆盖原有回调
     */
    public String tag;
    /**
     * 应答回调，收到应答或超时时被调用
     */
    public IMqttRespond callback;
    /**
     * 登记时间戳（毫秒）
     */
    public long regTime;
    /**
     * 响应超时时间，单位秒，0 或负数表示使用默认超时
     */
    public int timeOut;

    /**
     * 构造应答回调记录
     *
     * @param action   请求动作标识
     * @param tag      请求标识
     * @param callback 应答回调
     * @param regTime  登记时间戳（毫秒）
     */
    public MqttRespond(String action, String tag, IMqttRespond callback, long regTime) {
        this.action = action;
        this.tag = tag;
        this.callback = callback;
        this.regTime = regTime;
    }

    /**
     * 判断应答回调记录是否有效
     * <p>
     * action 与 tag 均非空时有效，超时检测时用于忽略已失效的回调记录。
     * </p>
     *
     * @return true-action 与 tag 均非空；false-action 或 tag 为空
     */
    public boolean isValid() {
        return !TextUtils.isEmpty(action) && !TextUtils.isEmpty(tag);
    }

    /**
     * 应答回调接口
     *
     * @param <T> 回调数据类型，当前应答处理实际传入 String（应答消息的 mode）
     */
    public interface IMqttRespond<T> {
        /**
         * 收到匹配的应答消息且应答成功时回调
         *
         * @param data 应答数据，当前为应答消息的 mode
         */
        void onReply(T data);

        /**
         * 应答失败或超时时回调
         *
         * @param errCode 错误码，取值见 MqttRespond 中的 ERR_* 常量或服务端返回的业务错误码
         */
        void onFail(int errCode);
    }
}
