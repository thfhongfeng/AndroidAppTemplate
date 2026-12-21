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

public class MqttManager {
    protected final String TAG = this.getClass().getSimpleName();

    protected MqttHelper mWorker;

    public MqttManager() {
        mWorker = new MqttHelper();
    }

    private boolean ENABLE = true;

    public void enable(boolean enable) {
        ENABLE = enable;
    }

    public boolean isMqttEnable() {
        return ENABLE;
    }

    protected Context mContext;
    private ConcurrentHashMap<String, MqttService.IConnectionCallback> mConnectCbMap = new ConcurrentHashMap<>();

    private MqttService.IMqttBinder mMqttBinder;
    private MqttService.IConnectionCallback mConnectionCallback;
    protected MqttConfig mConfig;

    protected ITopicRule mTopicRule;
    private volatile boolean mIsInitProcessing;

    private AcceptActionRegistry mAcceptActionRegistry = new AcceptActionRegistry();

    public synchronized void init(Context context, @NonNull MqttConfig config, @NonNull ITopicRule rule) {
        init(context, config, rule, null);
    }

    public synchronized void init(Context context, @NonNull MqttConfig config, @NonNull ITopicRule rule,
                                  IServiceListener listener) {
        mConfig = config;
        mTopicRule = rule;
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
        mAcceptActionRegistry.register(rule.getActionAcceptor(), mWorker, config);
        mIsInitProcessing = true;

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

        //绑定Mqtt Service
        bindMqttService();
    }

    public void addConnectListener(String tag, MqttService.IConnectionCallback callback) {
        mConnectCbMap.put(tag, callback);
    }

    public void removeConnectListener(String tag) {
        mConnectCbMap.remove(tag);
    }

    public synchronized void release() {
        if (!isMqttEnable()) {
            LogUtils.w(TAG, "init => not enable");
            return;
        }
        LogUtils.d(TAG, "release");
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
        if (mContext != null) {
            try {
                mContext.unbindService(mMqttConnection);
            } catch (Exception e) {
            }
        }
        mIsInitProcessing = false;
        mConnectionCallback = null;
        mConnectCbMap.clear();
        mConfig = null;
    }

    public synchronized void restart() {
        if (!isMqttEnable()) {
            return;
        }
        final Context context = mContext;
        final MqttConfig config = mConfig;
        final ITopicRule rule = mTopicRule;
        release();
        if (context == null || config == null) {
            return;
        }
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                init(context, config, rule);
            }
        });
    }

    public synchronized boolean isInit() {
        return mContext != null && mMqttBinder != null;
    }

    public synchronized boolean isInit(MqttRespond.IMqttRespond callback) {
        boolean init = isInit();
        if (!init && callback != null) {
            callback.onFail(MqttRespond.ERR_MQTT_SERVER_NOT_INIT);
        }
        return init;
    }

    public synchronized boolean isMqttConnected() {
        return isInit() && mWorker.isMqttConnected();
    }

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

    public <T> void reply(Topic requestTopic, ReplyData<T> replyData) {
        reply(requestTopic, replyData, 1, false);
    }

    public <T> void reply(Topic requestTopic, ReplyData<T> replyData, int qos, boolean retained) {
        if (!isMqttConnected()) {
            return;
        }
        mWorker.reply(requestTopic, replyData, qos, retained);
    }

    public void request(String tag, String action, String targetSubject, String targetFlag,
                        MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject, targetFlag, null, callback);
    }

    public void request(String tag, String action, String targetSubject, String targetFlag,
                        int timeout, MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject, targetFlag, null, timeout, callback);
    }

    public void request(String tag, String action, Topic.SubjectEnum targetSubject, String targetFlag,
                        int timeout, MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject.getContent(), targetFlag, null, timeout, callback);
    }

    public void request(String tag, String action, Topic.SubjectEnum targetSubject, String targetFlag,
                        MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject.getContent(), targetFlag, null, callback);
    }

    public <T> void request(String tag, String action, Topic.SubjectEnum targetSubject, String targetFlag, T data,
                            MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject.getContent(), targetFlag, data, callback);
    }

    public <T> void request(String tag, String action, Topic.SubjectEnum targetSubject, String targetFlag, T data,
                            int timeout, MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject.getContent(), targetFlag, data, timeout, callback);
    }

    public <T> void request(String tag, String action, String targetSubject, String targetFlag, T data,
                            MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject, targetFlag, data, 1, false, callback);
    }

    public <T> void request(String tag, String action, String targetSubject, String targetFlag, T data,
                            int timeout, MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject, targetFlag, data, 1, false, timeout, callback);
    }

    public <T> void request(String tag, String action, Topic.SubjectEnum targetSubject, String targetFlag,
                            T data, int qos, boolean retained, MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject.getContent(), targetFlag, data, qos, retained, callback);
    }

    public <T> void request(String tag, String action, Topic.SubjectEnum targetSubject, String targetFlag,
                            T data, int qos, boolean retained, int timeout, MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject.getContent(), targetFlag, data, qos, retained, timeout, callback);
    }

    public <T> void request(String tag, String action, String targetSubject, String targetFlag, T data,
                            int qos, boolean retained, MqttRespond.IMqttRespond<String> callback) {
        request(tag, action, targetSubject, targetFlag, data, qos, retained, 0, callback);
    }

    /**
     * @param tag           请求标识
     * @param action        请求动作标识
     * @param targetSubject 请求目标
     * @param targetFlag    请求目标详细标识
     * @param data          请求参数数据
     * @param qos
     * @param retained
     * @param timeout       请求超时时间：单位秒
     * @param callback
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

    public <T> void requestGroup(String action, String group, T data) {
        requestGroup(action, group, data, 1, false);
    }

    public <T> void requestGroup(String action, String group, T data, int qos, boolean retained) {
        mWorker.requestGroup(action, group, data, qos, retained);
    }

    public <T> void requestBroadcast(String action, T data) {
        requestBroadcast(action, data, 1, false);
    }

    public <T> void requestBroadcast(String action, T data, int qos, boolean retained) {
        mWorker.requestBroadcast(action, data, qos, retained);
    }

    private ServiceConnection mMqttConnection = new ServiceConnection() {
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

        // 当调用 unbindService 时，onServiceDisconnected 不一定会被立即调用，而是在系统认为适当的时机。
        // 系统可能会等待一段时间，直到认为没有其他组件再与服务保持连接，然后再触发 onServiceDisconnected。
        // 因此清理工作不要完全依赖在onServiceDisconnected中进行
        @Override
        public void onServiceDisconnected(ComponentName name) {
            LogUtils.d(TAG, "onServiceDisconnected name:" + name);
            mIsInitProcessing = false;
        }
    };

    private void bindMqttService() {
        if (mContext == null) {
            LogUtils.w(TAG, "bindMqttService fail for context is null");
            return;
        }
        Intent intent = new Intent(mContext, MqttService.class);
        intent.putExtra(MqttService.INTENT_CONFIG_DATA_KEY, mConfig);
        mContext.bindService(intent, mMqttConnection, Context.BIND_AUTO_CREATE);
    }

    public void clearResponseCb(String tag) {
        mWorker.clearResponseCb(tag);
    }

    public synchronized void clearAllResponseCb() {
        mWorker.clearAllResponseCb();
    }

    public void clearAllCb(String tag) {
        clearResponseCb(tag);
        mWorker.unListen(tag);
    }

    public interface IServiceListener {
        void onMqttServerConnected();

        void onMqttServerDisconnected(int reason, Throwable cause);
    }
}
