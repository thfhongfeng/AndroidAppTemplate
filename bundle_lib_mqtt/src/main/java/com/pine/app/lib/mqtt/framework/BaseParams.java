package com.pine.app.lib.mqtt.framework;

import java.io.Serializable;

/**
 * MQTT 通信基础参数
 * <p>
 * 随每次 MQTT 请求/应答（RequestData、ReplyData）一同上送，用于标识设备与客户端环境信息，
 * 便于服务端识别请求来源并进行统计、鉴权与问题排查。
 * </p>
 */
public class BaseParams implements Serializable {
    /**
     * 设备唯一标识（设备唯一编号），用于标识请求来源设备
     */
    private String flagId;
    /**
     * 应用标识，取值为应用包名（packageName）
     */
    private String appKey;
    /**
     * 应用版本号（整数形式），随应用发版递增
     */
    private int versionCode;
    /**
     * 应用版本名称，面向用户的展示版本号，如 "1.0.0"
     */
    private String versionName;

    /**
     * 设备型号，如 rk3576、rk3568 等
     */
    private String deviceModel;
    /**
     * SDK 类型，取值为构建渠道（BuildConfig.FLAVOR），用于区分产品/定制版本
     */
    private String sdkType;
    /**
     * 本机是否处于付费区
     */
    private boolean isPayZone;
    /**
     * 产品客户标识，表示当前设备所属的定制客户/产品线
     */
    private String productCustomer;

    public String getFlagId() {
        return flagId;
    }

    public void setFlagId(String flagId) {
        this.flagId = flagId;
    }

    public String getAppKey() {
        return appKey;
    }

    public void setAppKey(String appKey) {
        this.appKey = appKey;
    }

    public int getVersionCode() {
        return versionCode;
    }

    public void setVersionCode(int versionCode) {
        this.versionCode = versionCode;
    }

    public String getVersionName() {
        return versionName;
    }

    public void setVersionName(String versionName) {
        this.versionName = versionName;
    }

    public String getDeviceModel() {
        return deviceModel;
    }

    public void setDeviceModel(String deviceModel) {
        this.deviceModel = deviceModel;
    }

    public String getSdkType() {
        return sdkType;
    }

    public void setSdkType(String sdkType) {
        this.sdkType = sdkType;
    }

    public boolean isPayZone() {
        return isPayZone;
    }

    public void setPayZone(boolean payZone) {
        isPayZone = payZone;
    }

    public String getProductCustomer() {
        return productCustomer;
    }

    public void setProductCustomer(String productCustomer) {
        this.productCustomer = productCustomer;
    }

    @Override
    public String toString() {
        return "BaseParams{" +
                "flagId='" + flagId + '\'' +
                ", appKey='" + appKey + '\'' +
                ", versionCode=" + versionCode +
                ", versionName='" + versionName + '\'' +
                ", deviceModel='" + deviceModel + '\'' +
                ", sdkType='" + sdkType + '\'' +
                ", isPayZone=" + isPayZone +
                ", productCustomer='" + productCustomer + '\'' +
                '}';
    }
}
