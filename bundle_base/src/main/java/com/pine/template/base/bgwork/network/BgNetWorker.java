package com.pine.template.base.bgwork.network;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.telephony.PhoneStateListener;
import android.telephony.SignalStrength;

import com.pine.tool.util.AppUtils;
import com.pine.tool.util.LogUtils;
import com.pine.tool.util.NetWorkUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class BgNetWorker {
    private final static String TAG = BgNetWorker.class.getSimpleName();

    private static BgNetWorker instance;

    public synchronized static BgNetWorker getInstance() {
        if (instance == null) {
            instance = new BgNetWorker();
        }
        return instance;
    }

    private Context mContext;
    private Handler mMainHandler;

    private BgNetWorker() {
        mContext = AppUtils.getApplicationContext();
        mMainHandler = new Handler(Looper.getMainLooper());

        mMainHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                refreshNetworkState();
            }
        }, 3000);
    }

    private NetworkType mNetworkType = null;
    private int mWifiLevel = Integer.MIN_VALUE;
    private int mMobileLevel = Integer.MIN_VALUE;

    public String getNetWorkDesc() {
        if (mNetworkType == null) {
            return "未知";
        }
        switch (mNetworkType) {
            case NETWORK_2G:
                return "2G(" + (getMobileLevel() > -1
                        ? String.valueOf(getMobileLevel()) : "-") + ")";
            case NETWORK_3G:
                return "3G(" + (getMobileLevel() > -1
                        ? String.valueOf(getMobileLevel()) : "-") + ")";
            case NETWORK_4G:
                return "4G(" + (getMobileLevel() > -1
                        ? String.valueOf(getMobileLevel()) : "-") + ")";
            case NETWORK_5G:
                return "5G(" + (getMobileLevel() > -1
                        ? String.valueOf(getMobileLevel()) : "-") + ")";
            case NETWORK_ETHERNET:
                return "以太网";
            case NETWORK_WIFI:
                return "wifi(" + (getWifiLevel() > -1
                        ? String.valueOf(getWifiLevel()) : "-") + ")";
            default:
                return "-";
        }
    }

    public NetworkType getNetworkType() {
        return mNetworkType;
    }

    public int getWifiLevel() {
        return mWifiLevel;
    }

    public int getMobileLevel() {
        return mMobileLevel;
    }

    public NetworkType refreshNetworkState() {
        LogUtils.d(TAG, "refreshNetworkState");
        NetworkType networkType = BgNetworkUtils.getNetworkType();
        setNetworkType(networkType);
        return networkType;
    }

    private void setNetworkType(NetworkType networkType) {
        LogUtils.d(TAG, "setNetworkType cur:" + networkType + ", last:" + mNetworkType);
        if (mNetworkType != networkType) {
            mNetworkType = networkType;
            onNetworkType(null);
            if (BgNetworkUtils.isMobilType(mNetworkType)) {
                BgNetworkUtils.listenMobileSignal(mContext, mPhoneStateListener);
            } else {
                BgNetworkUtils.unListenMobileSignal(mContext, mPhoneStateListener);
            }
            if (isWifiType()) {
                onWifiLevel(true, null);
            }
        }
    }

    private void onNetworkType(OnNetworkChangedListener newListener) {
        if (mNetworkType == null) {
            return;
        }
        List<OnNetworkChangedListener> listeners = getListeners(newListener);
        boolean isWifiType = BgNetworkUtils.isWifiType(mNetworkType);
        boolean isMobileType = BgNetworkUtils.isMobilType(mNetworkType);
        for (OnNetworkChangedListener listener : listeners) {
            if (mNetworkType == NetworkType.NETWORK_NO) {
                listener.onDisconnected();
            } else {
                listener.onConnected(mNetworkType);
                if (isWifiType) {
                    listener.onWifiSignalChange(BgNetworkUtils.getWifiSignal(mContext));
                }
                if (isMobileType) {
                    listener.onMobileSignalChange(mMobileLevel);
                }
            }
        }
    }

    private void onWifiLevel(boolean checkEqual, OnNetworkChangedListener newListener) {
        int wifiLevel = BgNetworkUtils.getWifiSignal(mContext);
        if (!checkEqual || mWifiLevel != wifiLevel) {
            LogUtils.d(TAG, "onWifiLevel cur:" + wifiLevel + ", last:" + mWifiLevel);
            mWifiLevel = wifiLevel;
            List<OnNetworkChangedListener> listeners = getListeners(newListener);
            for (OnNetworkChangedListener listener : listeners) {
                listener.onWifiSignalChange(mWifiLevel);
            }
        }
    }

    PhoneStateListener mPhoneStateListener = new PhoneStateListener() {
        @Override
        public void onSignalStrengthsChanged(SignalStrength signalStrength) {
            super.onSignalStrengthsChanged(signalStrength);
            int mobileLevel = NetWorkUtils.getSignalLevel(signalStrength);
            if (mobileLevel != mMobileLevel) {
                mMobileLevel = mobileLevel;
                mMainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        onMobileLevel(null);
                    }
                });
            }
        }
    };

    private void onMobileLevel(OnNetworkChangedListener newListener) {
        List<OnNetworkChangedListener> listeners = getListeners(newListener);
        for (OnNetworkChangedListener listener : listeners) {
            listener.onMobileSignalChange(mMobileLevel);
        }
    }

    private Set<OnNetworkChangedListener> mNetworkChangedListeners = new HashSet<>();

    public void regNetworkChangedListener(final OnNetworkChangedListener listener) {
        if (listener == null) {
            return;
        }
        synchronized (mNetworkChangedListeners) {
            mNetworkChangedListeners.add(listener);
        }
        onNetworkType(listener);
        if (isWifiType()) {
            onWifiLevel(false, listener);
        }
        if (isMobilType()) {
            onMobileLevel(listener);
        }
    }

    public boolean isRegNetworkChangedListener(final OnNetworkChangedListener listener) {
        if (listener == null) {
            return false;
        }
        synchronized (mNetworkChangedListeners) {
            return mNetworkChangedListeners.contains(listener);
        }
    }

    public void unRegNetworkChangedListener(final OnNetworkChangedListener listener) {
        if (listener == null) {
            return;
        }
        synchronized (mNetworkChangedListeners) {
            mNetworkChangedListeners.remove(listener);
        }
    }

    public boolean isMobilType() {
        return BgNetworkUtils.isMobilType(mNetworkType);
    }

    public boolean isWifiType() {
        return BgNetworkUtils.isWifiType(mNetworkType);
    }

    public boolean isEthernet() {
        return BgNetworkUtils.isEthernet();
    }

    private List<OnNetworkChangedListener> getListeners(OnNetworkChangedListener newListener) {
        List<OnNetworkChangedListener> listeners = new ArrayList<>();
        if (newListener == null) {
            listeners = getSyncList(mNetworkChangedListeners);
        } else if (newListener != null) {
            listeners.add(newListener);
        }
        return listeners;
    }

    private <T> List<T> getSyncList(Set<T> listSet) {
        synchronized (listSet) {
            List<T> list = new ArrayList<>();
            for (T t : listSet) {
                list.add(t);
            }
            return list;
        }
    }
}
