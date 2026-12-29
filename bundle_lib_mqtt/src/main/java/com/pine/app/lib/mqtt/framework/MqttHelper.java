package com.pine.app.lib.mqtt.framework;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import androidx.annotation.NonNull;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.pine.app.lib.mqtt.framework.listener.MqttListener;
import com.pine.app.lib.mqtt.framework.listener.MqttRespond;
import com.pine.app.lib.mqtt.framework.service.MqttService;
import com.pine.tool.util.LogUtils;
import com.pine.tool.util.type.GsonFactory;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MQTT 消息协议辅助类（消息收发协议核心实现）
 * <p>
 * 负责主题拼接、请求/应答消息组包与解析、应答回调管理及消息监听分发：
 * 1. 通过 {@link ITopicRule} 构建点对点/组播/广播请求主题与应答主题
 * 2. 将请求/应答数据封装为 {@link RequestData}/{@link ReplyData}，JSON 序列化后发布
 * 3. 维护 action→tag 两级映射的应答回调表与消息监听表，并对应答回调进行超时检测
 * 4. 接收底层连接回调的原始消息（{@link #onRequestMsg}/{@link #onReplyMsg}），分发给对应监听者或应答回调
 * </p>
 */
public class MqttHelper {
    protected final String TAG = this.getClass().getSimpleName();

    // 应答回调默认超时时间，单位毫秒
    private final long RESPONSE_DEFAULT_TIMEOUT = 10 * 1000;

    // 上下文
    protected Context mContext;
    // 服务绑定的连接会话 Binder，用于发布/订阅消息与连接状态查询
    protected MqttService.MqttBinder mBinder;
    // 主题规则，负责主题的构建与解析
    protected ITopicRule mTopicRule;
    // MQTT 配置（本端标识、主题头、基础参数等）
    protected MqttConfig mConfig;
    // JSON 序列化工具
    protected Gson sGson = GsonFactory.createGson();

    // 应答回调表：key 为 action，value 为该 action 下按 tag 索引的应答回调
    protected ConcurrentHashMap<String, LinkedHashMap<String, MqttRespond>> mResponseCbMap = new ConcurrentHashMap<>();
    // 消息监听表：key 为 action，value 为该 action 下按 tag 索引的监听器
    protected ConcurrentHashMap<String, LinkedHashMap<String, MqttListener>> mListenersMap = new ConcurrentHashMap<>();
    // 主线程 Handler，用于投递应答超时检测任务
    protected Handler mResponseTimeoutH = new Handler(Looper.getMainLooper());

    /**
     * 初始化消息协议辅助对象
     *
     * @param context   上下文
     * @param binder    服务绑定的连接会话 Binder
     * @param config    MQTT 配置
     * @param topicRule 主题规则
     */
    public void init(@NonNull Context context, @NonNull MqttService.MqttBinder binder,
                     @NonNull MqttConfig config, @NonNull ITopicRule topicRule) {
        mContext = context;
        mBinder = binder;
        mConfig = config;
        mTopicRule = topicRule;
    }

    /**
     * 是否已完成初始化（配置或主题规则任一非空即视为已初始化）
     *
     * @return true-已初始化；false-未初始化
     */
    public boolean isInit() {
        return mConfig != null || mTopicRule != null;
    }

    /**
     * 是否已初始化且 MQTT 连接已建立
     *
     * @return true-已连接；false-未初始化或未连接
     */
    public synchronized boolean isMqttConnected() {
        return mBinder != null && mBinder.isMqttConnected();
    }

    /**
     * 释放资源
     * <p>
     * 移除全部待执行的应答超时检测任务，清空应答回调表与消息监听表，
     * 并将上下文、Binder、主题规则、配置重置为 null。
     * </p>
     */
    public synchronized void release() {
        mResponseTimeoutH.removeCallbacksAndMessages(null);
        mResponseCbMap.clear();
        mListenersMap.clear();
        mContext = null;
        mBinder = null;
        mTopicRule = null;
        mConfig = null;
    }

    /**
     * 回复请求（默认 QOS=1、非保留消息）
     *
     * @param requestTopic 收到的请求主题
     * @param replyData    回复数据
     */
    public <T> void reply(Topic requestTopic, ReplyData<T> replyData) {
        reply(requestTopic, replyData, 1, false);
    }

    /**
     * 回复请求
     * <p>
     * 执行流程：
     * 1. 未初始化时记录日志并直接返回
     * 2. 回复数据非空时刷新回复时间戳（replyTime）
     * 3. 按主题规则生成应答主题（接收者/发送者角色互换、阶段置为 reply），
     *    将回复数据序列化为 JSON 后发布
     * </p>
     *
     * @param requestTopic 收到的请求主题
     * @param replyData    回复数据
     * @param qos          消息质量等级（0/1/2）
     * @param retained     是否保留消息
     */
    public <T> void reply(Topic requestTopic, ReplyData<T> replyData, int qos, boolean retained) {
        if (!isInit()) {
            LogUtils.w(TAG, "MqttHelper is not init");
            return;
        }
        if (replyData != null) {
            replyData.setReplyTime(System.currentTimeMillis());
        }
        String replyTopic = mTopicRule.toReplyTopic(requestTopic, mConfig.getMySubject(), mConfig.getMyId());
        publish(replyTopic, sGson.toJson(replyData), qos, retained);
    }

    /**
     * 发送点对点请求（无请求数据，默认 QOS=1、非保留）
     *
     * @param action        请求动作标识
     * @param targetSubject 请求目标主体
     * @param targetFlag    请求目标详细标识
     */
    public void request(String action, String targetSubject, String targetFlag) {
        request(action, targetSubject, targetFlag, null);
    }

    /**
     * 发送点对点请求（无请求数据，目标主体为枚举，默认 QOS=1、非保留）
     *
     * @param action        请求动作标识
     * @param targetSubject 请求目标主体枚举
     * @param targetFlag    请求目标详细标识
     */
    public void request(String action, Topic.SubjectEnum targetSubject, String targetFlag) {
        request(action, targetSubject.getContent(), targetFlag, null);
    }

    /**
     * 发送点对点请求（带请求数据，目标主体为枚举，默认 QOS=1、非保留）
     *
     * @param action        请求动作标识
     * @param targetSubject 请求目标主体枚举
     * @param targetFlag    请求目标详细标识
     * @param data          请求参数数据
     */
    public <T> void request(String action, Topic.SubjectEnum targetSubject, String targetFlag, T data) {
        request(action, targetSubject.getContent(), targetFlag, data);
    }

    /**
     * 发送点对点请求（带请求数据，默认 QOS=1、非保留）
     *
     * @param action        请求动作标识
     * @param targetSubject 请求目标主体
     * @param targetFlag    请求目标详细标识
     * @param data          请求参数数据
     */
    public <T> void request(String action, String targetSubject, String targetFlag, T data) {
        request(action, targetSubject, targetFlag, data, 1, false);
    }

    /**
     * 发送点对点请求（目标主体为枚举，指定 QOS 与保留标志）
     *
     * @param action        请求动作标识
     * @param targetSubject 请求目标主体枚举
     * @param targetFlag    请求目标详细标识
     * @param data          请求参数数据
     * @param qos           消息质量等级（0/1/2）
     * @param retained      是否保留消息
     */
    public <T> void request(String action, Topic.SubjectEnum targetSubject, String targetFlag, T data, int qos, boolean retained) {
        request(action, targetSubject.getContent(), targetFlag, data, qos, retained);
    }

    /**
     * 发送点对点请求（最完整参数版本）
     * <p>
     * 执行流程：
     * 1. 未初始化时记录日志并直接返回
     * 2. 组包 RequestData：data 为 null 时仅携带基础参数，否则同时携带基础参数与 data
     * 3. 刷新请求时间戳（requestTime）
     * 4. 按主题规则构建点对点请求主题，序列化为 JSON 后发布
     * </p>
     *
     * @param action        请求动作标识
     * @param targetSubject 请求目标主体
     * @param targetFlag    请求目标详细标识
     * @param data          请求参数数据，可为 null
     * @param qos           消息质量等级（0/1/2）
     * @param retained      是否保留消息
     */
    public <T> void request(String action, String targetSubject, String targetFlag, T data, int qos, boolean retained) {
        if (!isInit()) {
            LogUtils.w(TAG, "MqttHelper is not init");
            return;
        }
        RequestData requestData;
        // data 为空时仅携带基础参数，否则同时组包基础参数与请求数据
        if (data == null) {
            requestData = RequestData.build(mConfig.getBaseParams());
        } else {
            requestData = RequestData.build(data, mConfig.getBaseParams());
        }
        requestData.setRequestTime(System.currentTimeMillis());
        // 按主题规则构建点对点请求主题并发布
        String topic = mTopicRule.buildTopicRequest(mConfig.getTopicHead(), mConfig.getMySubject(), mConfig.getMyId(), action, targetSubject, targetFlag);
        publish(topic, sGson.toJson(requestData), qos, retained);
    }

    /**
     * 发送组播请求（默认 QOS=1、非保留）
     *
     * @param action 请求动作标识
     * @param group  目标分组标识
     * @param data   请求参数数据
     */
    public <T> void requestGroup(String action, String group, T data) {
        requestGroup(action, group, data, 1, false);
    }

    /**
     * 发送组播请求
     * <p>
     * 未初始化时记录日志并直接返回；组包 RequestData 并刷新请求时间戳后，
     * 按主题规则构建组播请求主题并发布。
     * </p>
     *
     * @param action   请求动作标识
     * @param group    目标分组标识
     * @param data     请求参数数据，可为 null（仅携带基础参数）
     * @param qos      消息质量等级（0/1/2）
     * @param retained 是否保留消息
     */
    public <T> void requestGroup(String action, String group, T data, int qos, boolean retained) {
        if (!isInit()) {
            LogUtils.w(TAG, "MqttHelper is not init");
            return;
        }
        RequestData requestData;
        // data 为空时仅携带基础参数，否则同时组包基础参数与请求数据
        if (data == null) {
            requestData = RequestData.build(mConfig.getBaseParams());
        } else {
            requestData = RequestData.build(data, mConfig.getBaseParams());
        }
        requestData.setRequestTime(System.currentTimeMillis());
        // 按主题规则构建组播请求主题并发布
        String topic = mTopicRule.buildGroupRequest(mConfig.getTopicHead(), mConfig.getMySubject(), mConfig.getMyId(), group, action);
        publish(topic, sGson.toJson(requestData), qos, retained);
    }

    /**
     * 发送广播请求（默认 QOS=1、非保留）
     *
     * @param action 请求动作标识
     * @param data   请求参数数据
     */
    public <T> void requestBroadcast(String action, T data) {
        requestBroadcast(action, data, 1, false);
    }

    /**
     * 发送广播请求
     * <p>
     * 未初始化时记录日志并直接返回；组包 RequestData 并刷新请求时间戳后，
     * 按主题规则构建广播请求主题并发布。
     * </p>
     *
     * @param action   请求动作标识
     * @param data     请求参数数据，可为 null（仅携带基础参数）
     * @param qos      消息质量等级（0/1/2）
     * @param retained 是否保留消息
     */
    public <T> void requestBroadcast(String action, T data, int qos, boolean retained) {
        if (!isInit()) {
            LogUtils.w(TAG, "MqttHelper is not init");
            return;
        }
        RequestData requestData;
        // data 为空时仅携带基础参数，否则同时组包基础参数与请求数据
        if (data == null) {
            requestData = RequestData.build(mConfig.getBaseParams());
        } else {
            requestData = RequestData.build(data, mConfig.getBaseParams());
        }
        requestData.setRequestTime(System.currentTimeMillis());
        // 按主题规则构建广播请求主题并发布
        String topic = mTopicRule.buildBroadcastRequest(mConfig.getTopicHead(), mConfig.getMySubject(), mConfig.getMyId(), action);
        publish(topic, sGson.toJson(requestData), qos, retained);
    }

    /**
     * 登记应答回调（使用默认超时）
     *
     * @param action   请求动作标识，应答按该 action 匹配
     * @param tag      请求标识，相同 action 下相同 tag 会覆盖原有回调
     * @param callback 应答回调
     */
    public synchronized void addResponseCb(@NonNull String action, @NonNull String tag, MqttRespond.IMqttRespond<String> callback) {
        addResponseCb(action, tag, 0, callback);
    }

    /**
     * 登记应答回调并投递超时检测任务
     * <p>
     * 执行流程：
     * 1. action、tag 为空或 callback 为 null 时直接返回
     * 2. 以 action 为一级 key、tag 为二级 key 存入应答回调表，action 节点不存在时新建
     * 3. 在主线程 Handler 投递延迟任务，到达超时时间仍未收到应答则回调
     *    {@link MqttRespond#ERR_TIMEOUT}
     * </p>
     *
     * @param action   请求动作标识，应答按该 action 匹配
     * @param tag      请求标识，相同 action 下相同 tag 会覆盖原有回调
     * @param timeout  应答超时时间：单位秒，0 或负数表示使用默认超时（10 秒）
     * @param callback 应答回调
     */
    public synchronized void addResponseCb(@NonNull String action, @NonNull String tag, int timeout, MqttRespond.IMqttRespond<String> callback) {
        if (TextUtils.isEmpty(action) || TextUtils.isEmpty(tag) || callback == null) {
            return;
        }
        LinkedHashMap<String, MqttRespond> map = mResponseCbMap.get(action);
        // 优先复用已有 action 节点，不存在时新建
        if (map == null) {
            map = new LinkedHashMap<>();
            mResponseCbMap.put(action, map);
        }
        final MqttRespond cb = new MqttRespond(action, tag, callback, System.currentTimeMillis());
        cb.timeOut = timeout;
        long delay = timeout > 0 ? timeout * 1000L : RESPONSE_DEFAULT_TIMEOUT;
        map.put(tag, cb);
        // 投递超时检测任务，超时后由 checkResponseTimeout 触发失败回调
        mResponseTimeoutH.postDelayed(new Runnable() {
            @Override
            public void run() {
                checkResponseTimeout(cb);
            }
        }, delay);
    }

    /**
     * 应答超时检测
     * <p>
     * 回调已被应答处理或手动清理时直接忽略；仍存在于回调表中则先移除，
     * 再回调 {@link MqttRespond#ERR_TIMEOUT}。
     * </p>
     *
     * @param cb 待检测的应答回调
     */
    private synchronized void checkResponseTimeout(MqttRespond cb) {
        if (cb == null || !cb.isValid()) {
            return;
        }
        LinkedHashMap<String, MqttRespond> map = mResponseCbMap.get(cb.action);
        if (map == null || !map.containsKey(cb.tag)) {
            return;
        }
        // 先移除再回调，避免重复触发超时
        map.remove(cb.tag);
        if (cb.callback != null) {
            cb.callback.onFail(MqttRespond.ERR_TIMEOUT);
        }
    }

    /**
     * 清理指定请求标识的应答回调（遍历所有 action 移除对应 tag）
     *
     * @param tag 请求标识
     */
    public synchronized void clearResponseCb(@NonNull String tag) {
        if (TextUtils.isEmpty(tag)) {
            return;
        }
        Set<String> actions = mResponseCbMap.keySet();
        for (String action : actions) {
            LinkedHashMap<String, MqttRespond> map = mResponseCbMap.get(action);
            if (map != null) {
                map.remove(tag);
            }
        }
    }

    /**
     * 清理全部应答回调
     */
    public synchronized void clearAllResponseCb() {
        mResponseCbMap.clear();
    }

    /**
     * 监听指定 action 的请求消息（默认持久监听，收到消息后不移除）
     *
     * @param tag      监听标识
     * @param action   监听的请求动作标识
     * @param listener 消息监听器
     * @return true-注册成功；false-参数非法注册失败
     */
    public synchronized boolean listen(@NonNull String tag, String action, MqttListener.IMqttListener<String> listener) {
        return listen(tag, action, true, listener);
    }

    /**
     * 注册消息监听
     * <p>
     * 执行流程：
     * 1. action 或 tag 为空时返回 false
     * 2. 以 action 为一级 key、tag 为二级 key 存入消息监听表，相同 action 下相同 tag 会覆盖原有监听
     * 3. persist 为 true 时监听持久保留，为 false 时仅生效一次（收到一条消息后自动移除）
     * </p>
     *
     * @param tag      监听标识
     * @param action   监听的请求动作标识
     * @param persist  是否持久监听：true-持久保留；false-仅生效一次
     * @param listener 消息监听器
     * @return true-注册成功；false-参数非法注册失败
     */
    public synchronized boolean listen(@NonNull String tag, String action, boolean persist, MqttListener.IMqttListener<String> listener) {
        if (TextUtils.isEmpty(action) || TextUtils.isEmpty(tag)) {
            return false;
        }
        LinkedHashMap<String, MqttListener> map = mListenersMap.get(action);
        // 优先复用已有 action 节点，不存在时新建
        if (map == null) {
            map = new LinkedHashMap<>();
            mListenersMap.put(action, map);
        }
        MqttListener bean = new MqttListener(tag, listener, System.currentTimeMillis());
        bean.persist = persist;
        map.put(tag, bean);
        return true;
    }

    /**
     * 移除指定 action 下指定 tag 的监听
     *
     * @param tag    监听标识
     * @param action 监听的请求动作标识
     */
    public synchronized void unListen(@NonNull String tag, String action) {
        if (TextUtils.isEmpty(tag) || TextUtils.isEmpty(action)) {
            return;
        }
        LinkedHashMap<String, MqttListener> map = mListenersMap.get(action);
        if (map != null) {
            map.remove(tag);
        }
    }

    /**
     * 移除所有 action 下指定 tag 的监听
     *
     * @param tag 监听标识
     */
    public synchronized void unListen(@NonNull String tag) {
        if (TextUtils.isEmpty(tag)) {
            return;
        }
        Set<String> actions = mListenersMap.keySet();
        for (String action : actions) {
            LinkedHashMap<String, MqttListener> map = mListenersMap.get(action);
            if (map != null) {
                map.remove(tag);
            }
        }
    }

    /**
     * 发布消息（默认 QOS=1、非保留）
     *
     * @param topic 发布主题
     * @param msg   消息内容
     */
    protected void publish(String topic, String msg) {
        publish(topic, msg, 1, false);
    }

    /**
     * 发布消息（指定 QOS、非保留）
     *
     * @param topic 发布主题
     * @param msg   消息内容
     * @param qos   消息质量等级（0/1/2）
     */
    protected void publish(String topic, String msg, int qos) {
        publish(topic, msg, qos, false);
    }

    /**
     * 发布消息
     * <p>
     * 未连接时直接丢弃，不抛出异常。
     * </p>
     *
     * @param topic    发布主题
     * @param msg      消息内容
     * @param qos      消息质量等级（0/1/2）
     * @param retained 是否保留消息
     */
    protected void publish(String topic, String msg, int qos, boolean retained) {
        if (!isMqttConnected()) {
            return;
        }
        mBinder.publish(topic, msg, qos, retained);
    }

    /**
     * 批量订阅主题
     * <p>
     * 未连接时直接丢弃，不抛出异常。
     * </p>
     *
     * @param topic 订阅主题数组
     * @param qos   与主题数组一一对应的消息质量等级数组
     */
    protected void subscribe(String[] topic, int[] qos) {
        if (!isMqttConnected()) {
            return;
        }
        mBinder.subscribe(topic, qos);
    }

    /**
     * 处理收到的请求消息
     * <p>
     * 由底层连接在收到 request 阶段消息时回调，处理流程：
     * 1. 解析 JSON 消息体为 RequestData，提取 mode、BaseParams 与 requestTime
     * 2. 按 topic.action 查找已注册的监听器并逐个回调 onReceive
     * 3. 回调完成后移除非持久（persist=false）监听器，action 下已无监听器时移除该 action 节点
     * </p>
     *
     * @param topic 解析后的请求主题，action 为空时直接忽略
     * @param data  原始 JSON 消息体
     */
    public void onRequestMsg(@NonNull Topic topic, String data) {
        if (topic == null || TextUtils.isEmpty(topic.action)) {
            return;
        }
        try {
            // 解析请求消息体，提取 mode 与基础参数
            JSONObject object = new JSONObject(data);
            RequestData<String> requestData = RequestData.build(object.optString("mode"),
                    sGson.<BaseParams>fromJson(object.optString("BaseParams"), new TypeToken<BaseParams>() {
                    }.getType()));
            requestData.setRequestTime(object.optLong("requestTime"));
            LinkedHashMap<String, MqttListener> map = mListenersMap.get(topic.action);
            if (map != null) {
                Set<String> tags = map.keySet();
                List<String> removeTag = new ArrayList<>();
                for (String tag : tags) {
                    MqttListener listener = map.get(tag);
                    if (listener != null) {
                        if (listener.listener != null) {
                            listener.listener.onReceive(topic, requestData.getMode());
                        }
                        if (!listener.persist) {
                            removeTag.add(tag);
                        }
                    }
                }
                // 移除一次性监听器，节点为空时移除整个 action
                for (String tag : removeTag) {
                    map.remove(tag);
                }
                if (map.size() < 1) {
                    mListenersMap.remove(topic.action);
                }
            }
        } catch (JSONException e) {
            e.printStackTrace();
        }
    }

    /**
     * 处理收到的应答消息
     * <p>
     * 由底层连接在收到 reply 阶段消息时回调，处理流程：
     * 1. 解析 JSON 消息体为 ReplyData，提取 mode、BaseParams、replyTime、success、code、message
     * 2. 取出并移除 topic.action 对应的全部应答回调
     * 3. success 为 true 回调 onReply(mode)，否则回调 onFail(code)
     * </p>
     *
     * @param topic 解析后的应答主题，action 为空时直接忽略
     * @param data  原始 JSON 消息体
     */
    public void onReplyMsg(@NonNull Topic topic, String data) {
        if (topic == null || TextUtils.isEmpty(topic.action)) {
            return;
        }

        try {
            // 解析应答消息体
            JSONObject object = new JSONObject(data);
            ReplyData<String> replyData = ReplyData.build(object.optString("mode"));
            replyData.setBaseParams(sGson.<BaseParams>fromJson(object.optString("BaseParams"),
                    new TypeToken<BaseParams>() {
                    }.getType()));
            replyData.setReplyTime(object.optLong("replyTime"));
            replyData.setSuccess(object.optBoolean("success"));
            replyData.setCode(object.optInt("code"));
            replyData.setMessage(object.optString("message"));
            // 取出并移除该 action 下的全部应答回调，按应答结果分发
            LinkedHashMap<String, MqttRespond> map = mResponseCbMap.remove(topic.action);
            if (map != null) {
                Set<String> tags = map.keySet();
                for (String tag : tags) {
                    MqttRespond respond = map.get(tag);
                    if (respond != null && respond.callback != null) {
                        if (replyData.isSuccess()) {
                            respond.callback.onReply(replyData.getMode());
                        } else {
                            respond.callback.onFail(replyData.getCode());
                        }
                    }
                }
            }
        } catch (JSONException e) {
            e.printStackTrace();
        }
    }
}
