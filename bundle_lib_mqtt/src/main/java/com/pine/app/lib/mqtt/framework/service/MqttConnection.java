package com.pine.app.lib.mqtt.framework.service;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import com.pine.app.lib.mqtt.framework.ITopicRule;
import com.pine.app.lib.mqtt.framework.MqttConfig;
import com.pine.app.lib.mqtt.framework.MqttHelper;
import com.pine.app.lib.mqtt.framework.SubscribeInfo;
import com.pine.app.lib.mqtt.framework.Topic;
import com.pine.tool.util.LogUtils;
import com.pine.tool.util.NetWorkUtils;
import com.pine.tool.util.RandomUtils;

import org.eclipse.paho.android.service.MqttAndroidClient;
import org.eclipse.paho.client.mqttv3.IMqttActionListener;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.IMqttToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 单条MQTT连接会话
 * 每个MqttManager绑定MqttService时都会创建一个独立的MqttConnection，
 * 持有各自的MqttAndroidClient、MqttHelper、连接配置与连接回调，从而支持多个MQTT连接同时进行
 */
class MqttConnection {
    private final String TAG = this.getClass().getSimpleName();

    private final MqttService mService;
    private final String mConnKey;
    private final MqttService.MqttBinder mBinder;
    private final MqttConfig mConfig;

    private ITopicRule mTopicRule;
    private MqttHelper mWorker;
    private MqttService.IConnectionCallback mConnectCallback;

    private MqttAndroidClient mqttClient;
    private MqttConnectOptions connectOptions;

    private Handler mConnectHandler, mCheckHandler;

    private final boolean mAutoReconnectBySdk = true;

    // 以防mqtt sdk自动重连机制失效，建立检查连接机制
    private final long CHECK_START_DELAY = 2 * 60;     //单位:秒
    private final long CHECK_INTERVAL = 1 * 60;    //单位:秒
    private final int MAX_IDLE_COUNT = 9;   //检查连续指定次以上都发现没有连接，则认为连接出问题，重新建立mqtt连接。
    private ScheduledExecutorService mCheckMqttAliveExecutor;
    private int mCheckMqttIdleCount;
    private volatile boolean mMqttReleaseFlag;
    private volatile boolean mReleased;

    MqttConnection(MqttService service, @NonNull String connKey, MqttConfig config) {
        mService = service;
        mConnKey = connKey;
        mConfig = config;
        mBinder = new MqttService.MqttBinder(this);
        mConnectHandler = new Handler(Looper.getMainLooper());
        mCheckHandler = new Handler(Looper.getMainLooper());
    }

    MqttService.MqttBinder getBinder() {
        return mBinder;
    }

    String getConnKey() {
        return mConnKey;
    }

    void setConnectListener(MqttService.IConnectionCallback callback) {
        mConnectCallback = callback;
    }

    void setup(@NonNull MqttHelper worker, @NonNull ITopicRule rule) {
        synchronized (this) {
            mWorker = worker;
            mTopicRule = rule;
        }
        LogUtils.d(TAG, "[" + mConnKey + "] Mqtt service init...");
        if (mConfig == null || !mConfig.isValid()) {
            LogUtils.w(TAG, "[" + mConnKey + "] MqttClient connect fail for config is null or invalid, mConfig:" + mConfig);
            return;
        }
        if (mWorker == null || mTopicRule == null) {
            LogUtils.w(TAG, "[" + mConnKey + "] MqttClient connect fail for worker or topic rule is null, mWorker:" + mWorker + ", mTopicRule:" + mTopicRule);
            return;
        }
        mWorker.init(mService, mBinder, mConfig, mTopicRule);
        initClient();
        scheduleConnectCheck();
    }

    private void scheduleConnectCheck() {
        mMqttReleaseFlag = false;
        if (mCheckMqttAliveExecutor != null) {
            try {
                mCheckMqttAliveExecutor.shutdownNow();
                LogUtils.w(TAG, "[" + mConnKey + "] scheduleConnectCheck MqttClient check connect executor not null" +
                        ", shutdownNow and prepare to start new");
            } catch (Exception e) {
                LogUtils.e(TAG, "[" + mConnKey + "] scheduleConnectCheck MqttClient check connect executor not null, shutdownNow err:" + e);
            }
        }
        LogUtils.d(TAG, "[" + mConnKey + "] scheduleConnectCheck MqttClient check connect schedule start");
        mCheckMqttAliveExecutor = Executors.newSingleThreadScheduledExecutor();
        mCheckMqttAliveExecutor.scheduleAtFixedRate(new Runnable() {
            @Override
            public void run() {
                mCheckHandler.removeCallbacksAndMessages(null);
                mCheckHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (mMqttReleaseFlag) {
                            LogUtils.w(TAG, "[" + mConnKey + "] MqttClient check connect state -> release flag is true, ignore");
                            return;
                        }
                        if (!NetWorkUtils.checkNetWork()) {
                            LogUtils.w(TAG, "[" + mConnKey + "] MqttClient check connect state -> net is disconnected, ignore");
                            mCheckMqttIdleCount = 0;
                            return;
                        }
                        if (mqttClient == null || !mqttClient.isConnected()) {
                            mCheckMqttIdleCount++;
                            LogUtils.d(TAG, "[" + mConnKey + "] MqttClient check connect state -> disconnected idle count:"
                                    + mCheckMqttIdleCount);
                        } else {
                            mCheckMqttIdleCount = 0;
                            LogUtils.d(TAG, "[" + mConnKey + "] MqttClient check connect state -> connected");
                        }
                        if (mCheckMqttIdleCount > MAX_IDLE_COUNT) {
                            LogUtils.w(TAG, "[" + mConnKey + "] MqttClient check connect state -> disconnected more than "
                                    + MAX_IDLE_COUNT + " times, connect it by checkExecutor");
                            initClient();
                            connect(false);
                            mCheckMqttIdleCount = 0;
                            notifyReConnectByChecker();
                        }
                    }
                });
            }
        }, CHECK_START_DELAY, CHECK_INTERVAL, TimeUnit.SECONDS);
    }

    private synchronized void initClient() {
        if (mConfig == null || !mConfig.isValid()) {
            LogUtils.w(TAG, "[" + mConnKey + "] MqttClient init fail for config is null or invalid, mConfig:" + mConfig);
            return;
        }
        if (mqttClient != null) {
            LogUtils.d(TAG, "[" + mConnKey + "] connect mqtt client is not null");
            if (mqttClient.isConnected()) {
                LogUtils.d(TAG, "[" + mConnKey + "] connect mqtt client is already connected, return");
                return;
            }
            LogUtils.w(TAG, "[" + mConnKey + "] connect mqtt client for client state abnormal, close first");
            releaseMqtt();
        }
        String serverURI = mConfig.getHost();
        String clientId = mConfig.getMyId() + "_" + RandomUtils.getRandom(RandomUtils.NUMBERS, 8);
        LogUtils.d(TAG, "[" + mConnKey + "] Mqtt init:" + mConfig + ", clientId:" + clientId);
        mqttClient = new MqttAndroidClient(mService.getApplicationContext(), serverURI, clientId);
        mqttClient.setCallback(new MqttCallbackExtended() {
            @Override
            public void connectComplete(boolean reconnect, String serverURI) {
                LogUtils.d(TAG, "[" + mConnKey + "] (callback) Mqtt connect complete, reconnect:" + reconnect);
                onConnectSuccess();
            }

            @Override
            public void connectionLost(Throwable cause) {
                LogUtils.d(TAG, "[" + mConnKey + "] (callback) Connection lost " + cause
                        + " auto reconnect by mqtt sdk:" + mAutoReconnectBySdk);
                onConnectFail(cause);
            }

            @Override
            public void messageArrived(String topic, MqttMessage message) {
                LogUtils.i(TAG, "[" + mConnKey + "] messageArrived topic: " + topic);
                MqttHelper worker = mWorker;
                ITopicRule rule = mTopicRule;
                if (worker == null || rule == null) {
                    LogUtils.w(TAG, "[" + mConnKey + "] server not setup worker, ignore");
                    return;
                }
                try {
                    Topic scTopic = rule.parseTopic(mConfig.getTopicHead(), topic);
                    String data = "";
                    if (message != null) {
                        data = new String(message.getPayload(), StandardCharsets.UTF_8);
                    }
                    LogUtils.i(TAG, "[" + mConnKey + "] messageArrived message: "
                            + (data.length() > 800 ? data.substring(0, 794) + "......" : data));
                    if (scTopic != null && scTopic.isValid) {
                        try {
                            if (scTopic.isRequestTopic()) {
                                worker.onRequestMsg(scTopic, data);
                            } else if (scTopic.isReplyTopic()) {
                                worker.onReplyMsg(scTopic, data);
                            }
                        } catch (Exception e) {
                            LogUtils.e(TAG, "[" + mConnKey + "] onMsgArrived err:" + e);
                            e.printStackTrace();
                        }
                    }
                } catch (Exception e) {
                    LogUtils.d(TAG, "[" + mConnKey + "] Receive message exception:" + e);
                }
            }

            @Override
            public void deliveryComplete(IMqttDeliveryToken token) {
                LogUtils.d(TAG, "[" + mConnKey + "] deliveryComplete");
            }
        });
        LogUtils.d(TAG, "[" + mConnKey + "] mqttClient is created");
        connectOptions = new MqttConnectOptions();
        connectOptions.setAutomaticReconnect(mAutoReconnectBySdk);
        connectOptions.setCleanSession(true);
        connectOptions.setConnectionTimeout(mConfig.getConnectionTimeout());
        connectOptions.setKeepAliveInterval(mConfig.getKeepAliveInterval());
        connectOptions.setUserName(mConfig.getUsername());
        connectOptions.setPassword(mConfig.getPwd().toCharArray());
    }

    synchronized boolean isMqttConnected() {
        return mqttClient != null && mqttClient.isConnected();
    }

    private void onConnectSuccess() {
        mConnectOnce = true;
        mIsConnectOping = false;
        subscribeTopic();
        notifyConnected();
    }

    private void onConnectFail(Throwable cause) {
        notifyDisconnect(NetWorkUtils.checkNetWork()
                ? MqttService.IConnectionCallback.REASON_CONNECT_FAIL
                : MqttService.IConnectionCallback.REASON_NET_DISCONNECT, cause);
        mIsConnectOping = false;
        // 根据mqtt是否设置重连机制来决定是否需要主动重连
        if (!mAutoReconnectBySdk || !mConnectOnce) {
            LogUtils.d(TAG, "[" + mConnKey + "] schedule reconnect after 10 second for device_sdk not auto mode");
            //连接失败后延迟10秒重新连接
            mConnectHandler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    connect(false);
                }
            }, 10000);
        }
    }

    private volatile boolean mIsConnectOping;
    private volatile boolean mUserConnect, mUserDisConnect, mConnectOnce;

    synchronized void connect(boolean byUser) {
        mUserConnect = byUser;
        if (mqttClient == null) {
            LogUtils.w(TAG, "[" + mConnKey + "] mqttClient is null, ignore");
            return;
        }
        if (mIsConnectOping) {
            LogUtils.w(TAG, "[" + mConnKey + "] connect is processing, ignore");
            return;
        }
        try {
            if (mqttClient.isConnected()) {
                LogUtils.w(TAG, "[" + mConnKey + "] Client is connected, can't connect repeat.");
                return;
            }
            LogUtils.d(TAG, "[" + mConnKey + "] Connect start");
            mIsConnectOping = true;
            notifyConnecting();
            mConnectHandler.removeCallbacksAndMessages(null);
            mqttClient.connect(connectOptions, null, new IMqttActionListener() {
                @Override
                public void onSuccess(IMqttToken asyncActionToken) {
                    LogUtils.d(TAG, "[" + mConnKey + "] (connect) Connection success");
                    mConnectOnce = true;
                }

                @Override
                public void onFailure(IMqttToken asyncActionToken, Throwable e) {
                    LogUtils.d(TAG, "[" + mConnKey + "] (connect) Connection failure " + e
                            + " auto reconnect by mqtt sdk:" + mAutoReconnectBySdk);
                    if (!mConnectOnce) {
                        mIsConnectOping = false;
                        LogUtils.d(TAG, "[" + mConnKey + "] schedule connect after 10 second for never connect");
                        //连接失败后延迟10秒重新连接
                        mConnectHandler.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                connect(false);
                            }
                        }, 10000);
                    }
                }
            });
        } catch (MqttException e) {
            LogUtils.e(TAG, "[" + mConnKey + "] MqttException:" + e);
        } catch (Exception e) {
            LogUtils.e(TAG, "[" + mConnKey + "] Exception:" + e);
        }
    }

    synchronized void disconnect(boolean byUser) {
        mUserDisConnect = byUser;
        if (mqttClient == null) {
            return;
        }
        try {
            mConnectHandler.removeCallbacksAndMessages(null);
            mqttClient.disconnect(null, new IMqttActionListener() {
                @Override
                public void onSuccess(IMqttToken asyncActionToken) {
                    mIsConnectOping = false;
                    LogUtils.d(TAG, "[" + mConnKey + "] (disconnect) Success Disconnected");
                }

                @Override
                public void onFailure(IMqttToken asyncActionToken, Throwable exception) {
                    mIsConnectOping = false;
                    LogUtils.d(TAG, "[" + mConnKey + "] (disconnect) Failed to disconnect, exception:" + exception);
                }
            });
        } catch (MqttException e) {
            LogUtils.e(TAG, "[" + mConnKey + "] MqttException:" + e);
        } catch (Exception e) {
            LogUtils.e(TAG, "[" + mConnKey + "] Exception:" + e);
        }
    }

    private void subscribeTopic() {
        ITopicRule rule = mTopicRule;
        if (rule == null) {
            LogUtils.w(TAG, "[" + mConnKey + "] subscribeTopic fail for topic rule is null");
            return;
        }
        SubscribeInfo subscribe = mConfig.getSubscribeTopics(rule);
        LogUtils.d(TAG, "[" + mConnKey + "] subscribeTopic:" + subscribe);
        if (subscribe != null && subscribe.isValid()) {
            subscribe(subscribe.topics, subscribe.qos);
        }
    }

    synchronized void subscribe(final String[] topic, final int[] qos) {
        if (mqttClient == null) {
            return;
        }
        try {
            mqttClient.subscribe(topic, qos, null, new IMqttActionListener() {
                @Override
                public void onSuccess(IMqttToken asyncActionToken) {
                    LogUtils.d(TAG, "[" + mConnKey + "] (subscribe) Success Subscribed to " + Arrays.asList(topic));
                }

                @Override
                public void onFailure(IMqttToken asyncActionToken, Throwable exception) {
                    LogUtils.d(TAG, "[" + mConnKey + "] (subscribe) Failed to subscribe " + Arrays.asList(topic)
                            + ", exception:" + exception);
                }
            });
        } catch (MqttException e) {
            LogUtils.e(TAG, "[" + mConnKey + "] MqttException:" + e);
        } catch (Exception e) {
            LogUtils.e(TAG, "[" + mConnKey + "] Exception:" + e);
        }
    }

    synchronized void unsubscribe(final String topic) {
        if (mqttClient == null) {
            return;
        }
        try {
            mqttClient.unsubscribe(topic, null, new IMqttActionListener() {
                @Override
                public void onSuccess(IMqttToken asyncActionToken) {
                    LogUtils.d(TAG, "[" + mConnKey + "] (unsubscribe) Success unsubscribe to " + topic);
                }

                @Override
                public void onFailure(IMqttToken asyncActionToken, Throwable exception) {
                    LogUtils.d(TAG, "[" + mConnKey + "] (unsubscribe) Failed to unsubscribe " + topic + ", exception:" + exception);
                }
            });
        } catch (MqttException e) {
            LogUtils.e(TAG, "[" + mConnKey + "] MqttException:" + e);
        } catch (Exception e) {
            LogUtils.e(TAG, "[" + mConnKey + "] Exception:" + e);
        }
    }

    synchronized void publish(final String topic, final String msg, int qos, boolean retained) {
        if (mqttClient == null || !mqttClient.isConnected()) {
            return;
        }
        try {
            MqttMessage message = new MqttMessage();
            message.setPayload(msg.getBytes(StandardCharsets.UTF_8));
            message.setQos(qos);
            message.setRetained(retained);
            mqttClient.publish(topic, message, null, new IMqttActionListener() {
                @Override
                public void onSuccess(IMqttToken asyncActionToken) {
                    LogUtils.d(TAG, "[" + mConnKey + "] (publish) Success publish to " + topic + ", msg:" + msg);
                }

                @Override
                public void onFailure(IMqttToken asyncActionToken, Throwable exception) {
                    LogUtils.d(TAG, "[" + mConnKey + "] (publish) Failed to publish " + topic + ", exception:" + exception);
                }
            });
        } catch (MqttException e) {
            LogUtils.e(TAG, "[" + mConnKey + "] MqttException:" + e);
        } catch (Exception e) {
            LogUtils.e(TAG, "[" + mConnKey + "] Exception:" + e);
        }
    }

    private void releaseMqtt() {
        mConnectOnce = false;
        if (mConnectHandler != null) {
            mConnectHandler.removeCallbacksAndMessages(null);
        }
        if (mCheckHandler != null) {
            mCheckHandler.removeCallbacksAndMessages(null);
        }
        mIsConnectOping = false;
        if (mqttClient != null) {
            LogUtils.d(TAG, "[" + mConnKey + "] release mqttClient");
            try {
                mqttClient.unregisterResources();
                mqttClient.close();
            } catch (Exception e) {
                LogUtils.e(TAG, "[" + mConnKey + "] release mqttClient err:" + e);
            }
            mqttClient = null;
        }
    }

    synchronized void release() {
        if (mReleased) {
            return;
        }
        mReleased = true;
        LogUtils.d(TAG, "[" + mConnKey + "] release");
        mMqttReleaseFlag = true;
        if (mCheckMqttAliveExecutor != null) {
            try {
                mCheckMqttAliveExecutor.shutdownNow();
            } catch (Exception e) {
                LogUtils.e(TAG, "[" + mConnKey + "] release check executor err:" + e);
            }
            mCheckMqttAliveExecutor = null;
        }
        MqttHelper worker = mWorker;
        if (worker != null) {
            worker.release();
        }
        releaseMqtt();
        mWorker = null;
        mTopicRule = null;
        mConnectCallback = null;
        mService.onConnectionReleased(mConnKey);
    }

    private void notifyConnecting() {
        MqttService.IConnectionCallback cb = mConnectCallback;
        if (cb != null) {
            cb.onConnecting();
        }
    }

    private void notifyConnected() {
        MqttService.IConnectionCallback cb = mConnectCallback;
        if (cb != null) {
            cb.onConnected();
        }
    }

    private void notifyDisconnect(int reason, Throwable cause) {
        MqttService.IConnectionCallback cb = mConnectCallback;
        if (cb != null) {
            cb.onDisconnect(reason, cause);
        }
    }

    private void notifyReConnectByChecker() {
        MqttService.IConnectionCallback cb = mConnectCallback;
        if (cb != null) {
            cb.reConnectByChecker();
        }
    }
}
