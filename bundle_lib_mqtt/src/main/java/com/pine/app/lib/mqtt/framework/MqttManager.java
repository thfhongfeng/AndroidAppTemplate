package com.pine.app.lib.mqtt.framework;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.annotation.NonNull;

import com.pine.app.lib.mqtt.framework.listener.MqttRespond;
import com.pine.app.lib.mqtt.framework.service.MqttService;
import com.pine.tool.util.LogUtils;
import com.pine.tool.util.NetWorkUtils;

import java.util.concurrent.ConcurrentHashMap;

/**
 * MQTT 通信管理器（对外统一入口）
 * <p>
 * 封装 MQTT 连接的生命周期管理与消息收发能力，上层业务只与本类交互，不直接接触服务与协议细节：
 * 1. 绑定 {@link MqttService} 并维护本次绑定对应的连接会话（{@link MqttService.IMqttBinder}）
 * 2. 分发连接状态回调，包括服务级监听 {@link IServiceListener} 与按 tag 注册的
 *    {@link MqttService.IConnectionCallback}
 * 3. 注册带 {@link AcceptAction} 注解的动作处理方法，并提供 reply/request/组播/广播等消息发送接口
 * </p>
 */
public class MqttManager {
    protected final String TAG = this.getClass().getSimpleName();

    // 消息协议辅助对象，负责主题拼接、请求/应答消息组包与应答回调管理
    protected MqttHelper mWorker;

    /**
     * 构造 MQTT 管理器，同时创建内部消息协议辅助对象
     */
    public MqttManager() {
        mWorker = new MqttHelper();
    }

    // MQTT 功能总开关，关闭后 init/release/restart 会直接跳过
    private boolean ENABLE = true;

    /**
     * 设置 MQTT 功能开关
     *
     * @param enable true-启用；false-禁用
     */
    public void enable(boolean enable) {
        ENABLE = enable;
    }

    /**
     * MQTT 功能是否启用
     *
     * @return true-已启用；false-已禁用
     */
    public boolean isMqttEnable() {
        return ENABLE;
    }

    protected Context mContext;
    // 连接状态监听者集合，key 为调用方注册的 tag
    private ConcurrentHashMap<String, MqttService.IConnectionCallback> mConnectCbMap = new ConcurrentHashMap<>();

    // 服务绑定的连接会话 Binder，非空表示服务已连接
    private MqttService.IMqttBinder mMqttBinder;
    // 转发给 MqttService 的连接状态回调，负责把状态分发给 IServiceListener 与 mConnectCbMap
    private MqttService.IConnectionCallback mConnectionCallback;
    protected MqttConfig mConfig;

    protected ITopicRule mTopicRule;
    // 初始化处理中标记：bindService 为异步过程，用于防止重复绑定
    private volatile boolean mIsInitProcessing;

    // 动作处理方法注册表，维护 @AcceptAction 方法与监听回调的映射
    private AcceptActionRegistry mAcceptActionRegistry = new AcceptActionRegistry();

    /**
     * 初始化 MQTT 连接（不监听服务级连接状态）
     *
     * @param context 上下文
     * @param config  MQTT 配置
     * @param rule    主题规则
     */
    public synchronized void init(Context context, @NonNull MqttConfig config, @NonNull ITopicRule rule) {
        init(context, config, rule, null);
    }

    /**
     * 初始化 MQTT 连接并绑定 {@link MqttService}
     * <p>
     * 执行流程：
     * 1. 前置校验功能开关、配置完整性、是否已初始化或正在初始化，任一不满足则直接返回
     * 2. 注册动作接收者（{@link ITopicRule#getActionAcceptor()}）中带 {@link AcceptAction} 注解的方法
     * 3. 构建连接状态分发回调，把状态转发给本次传入的 {@link IServiceListener} 及已注册的监听者
     * 4. 绑定 MqttService，服务连接成功后由 ServiceConnection 注入监听者、工作对象与主题规则并发起连接
     * </p>
     *
     * @param context  上下文
     * @param config   MQTT 配置（服务器地址、本端标识、订阅配置等）
     * @param rule     主题规则，决定主题的构建与解析方式
     * @param listener 服务级连接状态监听，可为 null
     */
    public synchronized void init(Context context, @NonNull MqttConfig config, @NonNull ITopicRule rule,
                                  IServiceListener listener) {
        // 先暂存配置与主题规则，便于后续 restart 复用
        mConfig = config;
        mTopicRule = rule;
        // 前置校验：功能开关、配置完整性、是否已初始化或正在初始化
        if (!isMqttEnable()) {
            LogUtils.w(TAG, "init => not enable");
            return;
        }
        if (mConfig == null || mTopicRule == null) {
            LogUtils.w(TAG, "init => config or topic rule is null");
            return;
        }
        if (isInit()) {
            LogUtils.w(TAG, "init => already init");
            return;
        }
        if (mIsInitProcessing) {
            LogUtils.w(TAG, "init => init is processing");
            return;
        }
        LogUtils.d(TAG, "init");
        mContext = context;
        // 扫描并注册动作接收者中带 @AcceptAction 注解的方法，收到对应 action 的请求时自动回调
        mAcceptActionRegistry.register(rule.getActionAcceptor(), mWorker, config);
        mIsInitProcessing = true;

        // 构建连接状态分发回调，统一转发给 IServiceListener 与 mConnectCbMap 中的监听者
        mConnectionCallback = new MqttService.IConnectionCallback() {
            @Override
            public void onConnected() {
                if (listener != null) {
                    listener.onMqttServerConnected();
                }
                for (MqttService.IConnectionCallback callback : mConnectCbMap.values()) {
                    if (callback != null) {
                        callback.onConnected();
                    }
                }
            }

            @Override
            public void onConnecting() {
                for (MqttService.IConnectionCallback callback : mConnectCbMap.values()) {
                    if (callback != null) {
                        callback.onConnecting();
                    }
                }
            }

            @Override
            public void onDisconnect(int reason, Throwable cause) {
                for (MqttService.IConnectionCallback callback : mConnectCbMap.values()) {
                    if (callback != null) {
                        callback.onDisconnect(reason, cause);
                    }
                }
                if (listener != null) {
                    listener.onMqttServerDisconnected(reason, cause);
                }
            }

            @Override
            public void reConnectByChecker() {
                for (MqttService.IConnectionCallback callback : mConnectCbMap.values()) {
                    if (callback != null) {
                        callback.reConnectByChecker();
                    }
                }
            }
        };

        // 绑定 MqttService
        bindMqttService();
    }

    /**
     * 添加连接状态监听者
     *
     * @param tag      监听者标识，相同 tag 会覆盖原有监听者
     * @param callback 连接状态回调
     */
    public void addConnectListener(String tag, MqttService.IConnectionCallback callback) {
        mConnectCbMap.put(tag, callback);
    }

    /**
     * 移除连接状态监听者
     *
     * @param tag 监听者标识
     */
    public void removeConnectListener(String tag) {
        mConnectCbMap.remove(tag);
    }

    /**
     * 释放 MQTT 连接与会话资源
     * <p>
     * 清理全部应答回调，主动通知服务释放当前连接会话并解绑服务，最后重置初始化相关状态，
     * 使管理器回到未初始化状态，可再次调用 {@link #init}。
     * </p>
     */
    public synchronized void release() {
        if (!isMqttEnable()) {
            LogUtils.w(TAG, "init => not enable");
            return;
        }
        LogUtils.d(TAG, "release");
        // 清理尚未完成的应答回调
        clearAllResponseCb();
        MqttService.IMqttBinder binder = mMqttBinder;
        mMqttBinder = null;
        if (binder != null) {
            try {
                // 主动释放当前连接会话，避免多连接时服务仍被其他连接持有导致资源无法回收
                binder.release();
            } catch (Exception e) {
                LogUtils.e(TAG, "release binder err:" + e);
            }
        }
        // 解绑服务，清理工作不能依赖 onServiceDisconnected 回调
        if (mContext != null) {
            try {
                mContext.unbindService(mMqttConnection);
            } catch (Exception e) {
            }
        }
        // 重置初始化状态，允许后续重新 init
        mIsInitProcessing = false;
        mConnectionCallback = null;
        mConnectCbMap.clear();
        mConfig = null;
    }

    /**
     * 重启 MQTT 连接
     * <p>
     * 1. 先暂存当前上下文、配置与主题规则（{@link #release()} 会清空配置项）
     * 2. 释放旧连接
     * 3. 通过主线程 Handler 投递重新初始化，避免在释放流程中同步重入 init
     * </p>
     */
    public synchronized void restart() {
        if (!isMqttEnable()) {
            return;
        }
        // release 会清空成员变量，需先暂存原有配置
        final Context context = mContext;
        final MqttConfig config = mConfig;
        final ITopicRule rule = mTopicRule;
        release();
        if (context == null || config == null) {
            return;
        }
        // 投递到主线程执行重新初始化
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                init(context, config, rule);
            }
        });
    }

    /**
     * 是否已完成初始化（上下文已设置且已获取服务 Binder）
     *
     * @return true-已初始化；false-未初始化
     */
    public synchronized boolean isInit() {
        return mContext != null && mMqttBinder != null;
    }

    /**
     * 检查是否已初始化，未初始化时回调失败
     *
     * @param callback 应答回调，未初始化时回调 {@link MqttRespond#ERR_MQTT_SERVER_NOT_INIT}，可为 null
     * @return true-已初始化；false-未初始化
     */
    public synchronized boolean isInit(MqttRespond.IMqttRespond callback) {
        boolean init = isInit();
        if (!init && callback != null) {
            callback.onFail(MqttRespond.ERR_MQTT_SERVER_NOT_INIT);
        }
        return init;
    }

    /**
     * 是否已初始化且 MQTT 连接已建立
     *
     * @return true-已连接；false-未初始化或未连接
     */
    public synchronized boolean isMqttConnected() {
        return isInit() && mWorker.isMqttConnected();
    }

    /**
     * 检查 MQTT 是否已连接，未连接时按原因回调失败
     * <p>
     * 未初始化回调 {@link MqttRespond#ERR_MQTT_SERVER_NOT_INIT}；
     * 已初始化但未连接时，无网络回调 {@link MqttRespond#ERR_NO_NET}，
     * 否则回调 {@link MqttRespond#ERR_MQTT_NOT_PREPARED}。
     * </p>
     *
     * @param callback 应答回调，可为 null
     * @return true-已连接；false-未连接
     */
    public synchronized boolean isMqttConnected(MqttRespond.IMqttRespond callback) {
        if (!isInit(callback)) {
            return false;
        }
        boolean prepared = isMqttConnected();
        if (!prepared && callback != null) {
            callback.onFail(NetWorkUtils.checkNetWork()
                    ? MqttRespond.ERR_MQTT_NOT_PREPARED : MqttRespond.ERR_NO_NET);
        }
        return prepared;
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
     * 未连接时直接丢弃，不抛出异常。
     * </p>
     *
     * @param requestTopic 收到的请求主题
     * @param replyData    回复数据
     * @param qos          消息质量等级（0/1/2）
     * @param retained     是否保留消息
     */
    public <T> void reply(Topic requestTopic, ReplyData<T> replyData, int qos, boolean retained) {
        if (!isMqttConnected()) {
            return;
        }
        mWorker.reply(requestTopic, replyData, qos, retained);
    }

    /**
     * 发送点对点请求（无请求数据，默认 QOS=1、非保留）
     *
     * @param tag           请求标识
     * @param action        请求动作标识
     * @param targetSubject 请求目标主体
     * @param targetFlag    请求目标详细标识
     * @param callback      应答回调，可为 null
     */
    public void request(String tag, String action, String targetSubject, String targetFlag,
                        MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject, targetFlag, null, callback);
    }

    /**
     * 发送点对点请求（无请求数据，指定应答超时，默认 QOS=1、非保留）
     *
     * @param tag           请求标识
     * @param action        请求动作标识
     * @param targetSubject 请求目标主体
     * @param targetFlag    请求目标详细标识
     * @param timeout       应答超时时间：单位秒，0 表示使用默认超时
     * @param callback      应答回调，可为 null
     */
    public void request(String tag, String action, String targetSubject, String targetFlag,
                        int timeout, MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject, targetFlag, null, timeout, callback);
    }

    /**
     * 发送点对点请求（目标主体为枚举，无请求数据，指定应答超时）
     *
     * @param tag           请求标识
     * @param action        请求动作标识
     * @param targetSubject 请求目标主体枚举
     * @param targetFlag    请求目标详细标识
     * @param timeout       应答超时时间：单位秒，0 表示使用默认超时
     * @param callback      应答回调，可为 null
     */
    public void request(String tag, String action, Topic.SubjectEnum targetSubject, String targetFlag,
                        int timeout, MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject.getContent(), targetFlag, null, timeout, callback);
    }

    /**
     * 发送点对点请求（目标主体为枚举，无请求数据，默认 QOS=1、非保留）
     *
     * @param tag           请求标识
     * @param action        请求动作标识
     * @param targetSubject 请求目标主体枚举
     * @param targetFlag    请求目标详细标识
     * @param callback      应答回调，可为 null
     */
    public void request(String tag, String action, Topic.SubjectEnum targetSubject, String targetFlag,
                        MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject.getContent(), targetFlag, null, callback);
    }

    /**
     * 发送点对点请求（目标主体为枚举，带请求数据，默认 QOS=1、非保留）
     *
     * @param tag           请求标识
     * @param action        请求动作标识
     * @param targetSubject 请求目标主体枚举
     * @param targetFlag    请求目标详细标识
     * @param data          请求参数数据
     * @param callback      应答回调，可为 null
     */
    public <T> void request(String tag, String action, Topic.SubjectEnum targetSubject, String targetFlag, T data,
                            MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject.getContent(), targetFlag, data, callback);
    }

    /**
     * 发送点对点请求（目标主体为枚举，带请求数据，指定应答超时，默认 QOS=1、非保留）
     *
     * @param tag           请求标识
     * @param action        请求动作标识
     * @param targetSubject 请求目标主体枚举
     * @param targetFlag    请求目标详细标识
     * @param data          请求参数数据
     * @param timeout       应答超时时间：单位秒，0 表示使用默认超时
     * @param callback      应答回调，可为 null
     */
    public <T> void request(String tag, String action, Topic.SubjectEnum targetSubject, String targetFlag, T data,
                            int timeout, MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject.getContent(), targetFlag, data, timeout, callback);
    }

    /**
     * 发送点对点请求（带请求数据，默认 QOS=1、非保留）
     *
     * @param tag           请求标识
     * @param action        请求动作标识
     * @param targetSubject 请求目标主体
     * @param targetFlag    请求目标详细标识
     * @param data          请求参数数据
     * @param callback      应答回调，可为 null
     */
    public <T> void request(String tag, String action, String targetSubject, String targetFlag, T data,
                            MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject, targetFlag, data, 1, false, callback);
    }

    /**
     * 发送点对点请求（带请求数据，指定应答超时，默认 QOS=1、非保留）
     *
     * @param tag           请求标识
     * @param action        请求动作标识
     * @param targetSubject 请求目标主体
     * @param targetFlag    请求目标详细标识
     * @param data          请求参数数据
     * @param timeout       应答超时时间：单位秒，0 表示使用默认超时
     * @param callback      应答回调，可为 null
     */
    public <T> void request(String tag, String action, String targetSubject, String targetFlag, T data,
                            int timeout, MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject, targetFlag, data, 1, false, timeout, callback);
    }

    /**
     * 发送点对点请求（目标主体为枚举，指定 QOS 与保留标志）
     *
     * @param tag           请求标识
     * @param action        请求动作标识
     * @param targetSubject 请求目标主体枚举
     * @param targetFlag    请求目标详细标识
     * @param data          请求参数数据
     * @param qos           消息质量等级（0/1/2）
     * @param retained      是否保留消息
     * @param callback      应答回调，可为 null
     */
    public <T> void request(String tag, String action, Topic.SubjectEnum targetSubject, String targetFlag,
                            T data, int qos, boolean retained, MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject.getContent(), targetFlag, data, qos, retained, callback);
    }

    /**
     * 发送点对点请求（目标主体为枚举，指定 QOS、保留标志与应答超时）
     *
     * @param tag           请求标识
     * @param action        请求动作标识
     * @param targetSubject 请求目标主体枚举
     * @param targetFlag    请求目标详细标识
     * @param data          请求参数数据
     * @param qos           消息质量等级（0/1/2）
     * @param retained      是否保留消息
     * @param timeout       应答超时时间：单位秒，0 表示使用默认超时
     * @param callback      应答回调，可为 null
     */
    public <T> void request(String tag, String action, Topic.SubjectEnum targetSubject, String targetFlag,
                            T data, int qos, boolean retained, int timeout, MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject.getContent(), targetFlag, data, qos, retained, timeout, callback);
    }

    /**
     * 发送点对点请求（指定 QOS 与保留标志，使用默认应答超时）
     *
     * @param tag           请求标识
     * @param action        请求动作标识
     * @param targetSubject 请求目标主体
     * @param targetFlag    请求目标详细标识
     * @param data          请求参数数据
     * @param qos           消息质量等级（0/1/2）
     * @param retained      是否保留消息
     * @param callback      应答回调，可为 null
     */
    public <T> void request(String tag, String action, String targetSubject, String targetFlag, T data,
                            int qos, boolean retained, MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject, targetFlag, data, qos, retained, 0, callback);
    }

    /**
     * 发送点对点请求（最完整参数版本）
     * <p>
     * 未连接时直接返回；callback 不为 null 时先登记应答回调（含超时检测），再发布请求消息。
     * </p>
     *
     * @param tag           请求标识
     * @param action        请求动作标识
     * @param targetSubject 请求目标主体
     * @param targetFlag    请求目标详细标识
     * @param data          请求参数数据，可为 null
     * @param qos           消息质量等级（0/1/2）
     * @param retained      是否保留消息
     * @param timeout       应答超时时间：单位秒，0 表示使用默认超时
     * @param callback      应答回调，可为 null（不关心应答结果）
     */
    public <T> void request(String tag, String action, String targetSubject, String targetFlag, T data,
                            int qos, boolean retained, int timeout, MqttRespond.IMqttRespond<String> callback) {
        if (!isMqttConnected()) {
            return;
        }
        if (callback != null) {
            mWorker.addResponseCb(action, tag, timeout, callback);
        }
        mWorker.request(action, targetSubject, targetFlag, data, qos, retained);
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
     * 发送组播请求（指定 QOS 与保留标志，不登记应答回调）
     *
     * @param action   请求动作标识
     * @param group    目标分组标识
     * @param data     请求参数数据
     * @param qos      消息质量等级（0/1/2）
     * @param retained 是否保留消息
     */
    public <T> void requestGroup(String action, String group, T data, int qos, boolean retained) {
        mWorker.requestGroup(action, group, data, qos, retained);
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
     * 发送广播请求（指定 QOS 与保留标志，不登记应答回调）
     *
     * @param action   请求动作标识
     * @param data     请求参数数据
     * @param qos      消息质量等级（0/1/2）
     * @param retained 是否保留消息
     */
    public <T> void requestBroadcast(String action, T data, int qos, boolean retained) {
        mWorker.requestBroadcast(action, data, qos, retained);
    }

    /**
     * MQTT 服务绑定连接回调
     */
    private ServiceConnection mMqttConnection = new ServiceConnection() {
        /**
         * 服务绑定成功回调
         * <p>
         * 保存连接会话 Binder 并重置初始化中标记，依次注入连接监听者、工作对象与主题规则，最后发起连接。
         * </p>
         *
         * @param name    绑定的服务组件
         * @param service 服务返回的 Binder
         */
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            LogUtils.d(TAG, "onServiceConnected name:" + name);
            MqttService.IMqttBinder binder = (MqttService.IMqttBinder) service;
            mMqttBinder = binder;
            mIsInitProcessing = false;
            binder.setConnectListener(mConnectionCallback);
            binder.setup(mWorker, mTopicRule);
            binder.connect();
        }

        /**
         * 服务断开连接回调
         * <p>
         * 当调用 unbindService 时，onServiceDisconnected 不一定会被立即调用，而是在系统认为适当的时机。
         * 系统可能会等待一段时间，直到认为没有其他组件再与服务保持连接，然后再触发 onServiceDisconnected。
         * 因此清理工作不要完全依赖在 onServiceDisconnected 中进行，此处仅重置初始化中标记。
         * </p>
         *
         * @param name 断开的服务组件
         */
        @Override
        public void onServiceDisconnected(ComponentName name) {
            LogUtils.d(TAG, "onServiceDisconnected name:" + name);
            mIsInitProcessing = false;
        }
    };

    /**
     * 绑定 MQTT 服务
     * <p>
     * 将配置作为 Intent 附加数据传给 {@link MqttService}，服务在 onBind 时据此创建独立的连接会话。
     * </p>
     */
    private void bindMqttService() {
        if (mContext == null) {
            LogUtils.w(TAG, "bindMqttService fail for context is null");
            return;
        }
        Intent intent = new Intent(mContext, MqttService.class);
        intent.putExtra(MqttService.INTENT_CONFIG_DATA_KEY, mConfig);
        // 使用 BIND_AUTO_CREATE 绑定，保证服务在绑定期间存活
        mContext.bindService(intent, mMqttConnection, Context.BIND_AUTO_CREATE);
    }

    /**
     * 清理指定请求标识的应答回调
     *
     * @param tag 请求标识
     */
    public void clearResponseCb(String tag) {
        mWorker.clearResponseCb(tag);
    }

    /**
     * 清理全部应答回调
     */
    public synchronized void clearAllResponseCb() {
        mWorker.clearAllResponseCb();
    }

    /**
     * 清理指定 tag 的全部回调（包括应答回调与消息监听）
     *
     * @param tag 请求标识 / 监听标识
     */
    public void clearAllCb(String tag) {
        clearResponseCb(tag);
        mWorker.unListen(tag);
    }

    /**
     * 服务级 MQTT 连接状态监听
     */
    public interface IServiceListener {
        /**
         * MQTT 服务器连接成功
         */
        void onMqttServerConnected();

        /**
         * MQTT 服务器连接断开
         *
         * @param reason 断开原因码，见 {@link MqttService.IConnectionCallback} 中的 REASON_ 常量
         * @param cause  导致断开的异常，可为 null
         */
        void onMqttServerDisconnected(int reason, Throwable cause);
    }
}
