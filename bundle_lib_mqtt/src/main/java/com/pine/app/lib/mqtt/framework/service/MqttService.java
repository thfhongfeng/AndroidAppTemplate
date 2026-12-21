package com.pine.app.lib.mqtt.framework.service;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.pine.app.lib.mqtt.framework.ITopicRule;
import com.pine.app.lib.mqtt.framework.MqttConfig;
import com.pine.app.lib.mqtt.framework.MqttHelper;
import com.pine.tool.util.LogUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 支持多个MQTT连接同时进行的服务
 * 每次bindService都会创建一个独立的MqttConnection连接会话并返回对应的MqttBinder，
 * 各个连接之间互相独立，互不影响
 */
public class MqttService extends Service {
    private final String TAG = this.getClass().getSimpleName();
    public static final String INTENT_CONFIG_DATA_KEY = "config";

    // 连接会话集合，key 为连接标识
    private final ConcurrentHashMap<String, MqttConnection> mConnectionMap = new ConcurrentHashMap<>();
    private final AtomicLong mConnectionIdGen = new AtomicLong(0);

    @Override
    public void onCreate() {
        super.onCreate();
        LogUtils.d(TAG, "onCreate");
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        MqttConfig config = intent == null ? null
                : (MqttConfig) intent.getSerializableExtra(INTENT_CONFIG_DATA_KEY);
        String connKey = String.valueOf(mConnectionIdGen.incrementAndGet());
        MqttConnection connection = new MqttConnection(this, connKey, config);
        mConnectionMap.put(connKey, connection);
        LogUtils.d(TAG, "onBind connKey:" + connKey + ", config:" + config
                + ", connection count:" + mConnectionMap.size());
        return connection.getBinder();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        LogUtils.d(TAG, "onUnbind");
        return super.onUnbind(intent);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        LogUtils.d(TAG, "onStartCommand");
        return super.onStartCommand(intent, flags, startId);
    }

    @Override
    public void onDestroy() {
        LogUtils.d(TAG, "onDestroy, release all connections:" + mConnectionMap.size());
        List<MqttConnection> connections = new ArrayList<>(mConnectionMap.values());
        mConnectionMap.clear();
        for (MqttConnection connection : connections) {
            connection.release();
        }
        super.onDestroy();
    }

    void onConnectionReleased(String connKey) {
        mConnectionMap.remove(connKey);
        LogUtils.d(TAG, "onConnectionReleased connKey:" + connKey
                + ", connection count:" + mConnectionMap.size());
    }

    /**
     * 单个连接会话对应的Binder，所有操作都作用于其所属的连接会话
     */
    public static class MqttBinder extends Binder implements IMqttBinder {
        private final MqttConnection mConnection;

        MqttBinder(@NonNull MqttConnection connection) {
            mConnection = connection;
        }

        @Override
        public void setConnectListener(IConnectionCallback callback) {
            mConnection.setConnectListener(callback);
        }

        @Override
        public void setup(@NonNull MqttHelper worker, @NonNull ITopicRule rule) {
            mConnection.setup(worker, rule);
        }

        @Override
        public boolean isMqttConnected() {
            return mConnection.isMqttConnected();
        }

        @Override
        public void connect() {
            mConnection.connect(true);
        }

        @Override
        public void disconnect() {
            mConnection.disconnect(true);
        }

        @Override
        public void publish(String topic, String msg, int qos, boolean retained) {
            mConnection.publish(topic, msg, qos, retained);
        }

        @Override
        public void unsubscribe(String topic) {
            mConnection.unsubscribe(topic);
        }

        @Override
        public void subscribe(String[] topic, int[] qos) {
            mConnection.subscribe(topic, qos);
        }

        @Override
        public void release() {
            mConnection.release();
        }
    }

    public interface IMqttBinder {
        void setConnectListener(IConnectionCallback callback);

        void setup(@NonNull MqttHelper worker, @NonNull ITopicRule rule);

        boolean isMqttConnected();

        void connect();

        void disconnect();

        void publish(String topic, String msg, int qos, boolean retained);

        void unsubscribe(String topic);

        void subscribe(String[] topic, int[] qos);

        void release();
    }

    public interface IConnectionCallback {
        int REASON_DEFAULT = 0;
        int REASON_EXCEPTION = 1;
        int REASON_FUN_NOT_ENABLE = 2;
        int REASON_NOT_INIT = 3;
        int REASON_CONNECT_FAIL = 4;
        int REASON_NET_DISCONNECT = 5;
        int REASON_SUBSCRIBE_FAIL = 6;
        int REASON_RELEASE = 7;

        void onConnected();

        void onConnecting();

        void onDisconnect(int errCode, Throwable cause);

        void reConnectByChecker();
    }
}
