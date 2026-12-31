package com.pine.tool.request;

import android.content.Context;
import android.text.TextUtils;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.pine.tool.R;
import com.pine.tool.exception.MessageException;
import com.pine.tool.request.IRequestManager.RequestType;
import com.pine.tool.request.callback.BitmapCallback;
import com.pine.tool.request.callback.BytesCallback;
import com.pine.tool.request.callback.DataResponseCallback;
import com.pine.tool.request.callback.DownloadCallback;
import com.pine.tool.request.callback.JsonCallback;
import com.pine.tool.request.callback.StringCallback;
import com.pine.tool.request.callback.UploadCallback;
import com.pine.tool.request.interceptor.IRequestInterceptor;
import com.pine.tool.request.interceptor.IResponseInterceptor;
import com.pine.tool.util.AppUtils;
import com.pine.tool.util.LogUtils;
import com.yanzhenjie.nohttp.Headers;

import java.net.ConnectException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Created by tanghongfeng on 2018/9/7.
 */

public class RequestManager {
    private final static String TAG = LogUtils.makeLogTag(RequestManager.class);
    private static Context mApplicationContext;
    private static IRequestManager mRequestManagerImpl;

    // 正在进行的请求
    private static HashMap<String, RequestBean> mLoadingRequestMap = null;

    private static List<IRequestInterceptor> mRequestInterceptorList = new ArrayList<>();

    private static List<IResponseInterceptor> mResponseInterceptorList = new ArrayList<>();

    /**
     * 初始化
     *
     * @param context
     */
    public static void init(Context context, @NonNull IRequestManagerFactory factory) {
        init(context, new HashMap<String, String>(), factory);
    }

    /**
     * 初始化
     *
     * @param context
     * @param header
     */
    public static void init(Context context, HashMap<String, String> header, @NonNull IRequestManagerFactory factory) {
        if (context != null) {
            mApplicationContext = context;
        } else {
            mApplicationContext = AppUtils.getApplication();
        }
        mRequestManagerImpl = factory.makeRequestManager();
        mRequestManagerImpl.init(context, header);
        mLoadingRequestMap = new HashMap<>();
    }

    private static HashMap<String, String> mGlobalRequestParams = null;
    private static IDynamicParamBuilder mDynamicParamBuilder = null;

    public static void addGlobalRequestParams(HashMap<String, String> staticParams) {
        addGlobalRequestParams(staticParams, null);
    }

    public static void addGlobalRequestParams(HashMap<String, String> staticParams, IDynamicParamBuilder dynamicParamBuilder) {
        mGlobalRequestParams = staticParams;
        mDynamicParamBuilder = dynamicParamBuilder;
    }

    public static void addGlobalResponseInterceptor(IResponseInterceptor interceptor) {
        if (!mResponseInterceptorList.contains(interceptor)) {
            mResponseInterceptorList.add(interceptor);
            LogUtils.releaseLog(TAG, "Global response interceptor: " + interceptor.getClass() + " was added");
        }
    }

    public static void addGlobalRequestInterceptor(IRequestInterceptor interceptor) {
        if (!mRequestInterceptorList.contains(interceptor)) {
            mRequestInterceptorList.add(interceptor);
            LogUtils.releaseLog(TAG, "Global request interceptor: " + interceptor.getClass() + " was added");
        }
    }

    // Bytes Array请求
    public static boolean setBytesRequest(@NonNull RequestBean requestBean, BytesCallback callback) {
        return setDataRequest(requestBean, callback, RequestType.BYTES);
    }

    // String请求
    public static boolean setStringRequest(@NonNull RequestBean requestBean, StringCallback callback) {
        return setDataRequest(requestBean, callback, RequestType.STRING);
    }

    // json请求
    public static boolean setJsonRequest(@NonNull RequestBean requestBean, JsonCallback callback) {
        requestBean.setBodyContentType(Headers.HEAD_VALUE_CONTENT_TYPE_JSON);
        return setDataRequest(requestBean, callback, RequestType.JSON);
    }

    // Bitmap请求
    public static boolean setBitmapRequest(@NonNull RequestBean requestBean, BitmapCallback callback) {
        return setDataRequest(requestBean, callback, RequestType.BITMAP);
    }

    private static String getParamsStr(@NonNull RequestBean requestBean) {
        String retStr = "";
        if (requestBean.getParams() != null) {
            retStr = requestBean.getParams().toString();
            if (retStr.length() > 2000) {
                retStr = retStr.substring(0, 2000) + " ...";
            }
        }
        return retStr;
    }

    private static String getResponseDataLog(Response response) {
        String retStr = "";
        if (response.getData() != null) {
            retStr = response.getData().toString();
            if (retStr.length() > 2000) {
                retStr = retStr.substring(0, 2000) + " ...";
            }
        }
        return retStr;
    }

    private static boolean setDataRequest(@NonNull RequestBean requestBean, DataResponseCallback callback, RequestType requestType) {
        addGlobalParams(requestBean);
        requestBean.setRequestType(requestType);
        requestBean.setCallback(callback);
        if (mRequestInterceptorList != null) {
            for (int i = 0; i < mRequestInterceptorList.size(); i++) {
                if (mRequestInterceptorList.get(i).onIntercept(requestBean.getWhat(), requestBean)) {
                    if (callback != null) {
                        callback.onCancel(requestBean.getWhat());
                    }
                    return false;
                }
            }
        }
        mLoadingRequestMap.put(requestBean.getKey(), requestBean);

        LogUtils.d(TAG, "Request in " + requestType.toString() + " queue - " + requestBean.getModuleTag() +
                "(what:" + requestBean.getWhat() + ")" + "\r\n- url: " +
                requestBean.getUrl() + "\r\n- params:" + getParamsStr(requestBean) +
                "\r\n- Cookies: " + getCookiesLog());
        if (callback instanceof StringCallback || callback instanceof JsonCallback) {
            mRequestManagerImpl.setStringRequest(requestBean, getResponseListener(requestBean, callback));
        } else if (callback instanceof BitmapCallback) {
            mRequestManagerImpl.setBitmapRequest(requestBean, getResponseListener(requestBean, callback));
        } else if (callback instanceof BytesCallback) {
            mRequestManagerImpl.setBytesRequest(requestBean, getResponseListener(requestBean, callback));
        }
        return true;
    }

    // 下载文件
    public static boolean setDownloadRequest(@NonNull DownloadRequestBean requestBean, DownloadCallback callback) {
        requestBean.setRequestType(RequestType.DOWNLOAD);
        requestBean.setCallback(callback);
        if (mRequestInterceptorList != null) {
            for (int i = 0; i < mRequestInterceptorList.size(); i++) {
                if (mRequestInterceptorList.get(i).onIntercept(requestBean.getWhat(), requestBean)) {
                    if (callback != null) {
                        callback.onCancel(requestBean.getWhat());
                    }
                    return false;
                }
            }
        }
        mLoadingRequestMap.put(requestBean.getKey(), requestBean);

        LogUtils.d(TAG, "Request in " + requestBean.getRequestType().toString() + " queue - " + requestBean.getModuleTag() +
                "(what:" + requestBean.getWhat() + ")" + "\r\n- url: " +
                requestBean.getUrl() + "\r\n -params: " + getParamsStr(requestBean) +
                "\r\n- Cookies: " + getCookiesLog());
        mRequestManagerImpl.setDownloadRequest(requestBean, getDownloadListener(requestBean, callback));
        return true;
    }

    /**
     * 上传文件
     *
     * @param requestBean
     * @param processCallback
     * @param requestCallback
     * @return false表示请求没有被发送出去；true表示请求正常发出
     */
    public static boolean setUploadRequest(@NonNull UploadRequestBean requestBean,
                                           UploadCallback processCallback, JsonCallback requestCallback) {
        requestBean.setRequestType(RequestType.UPLOAD);
        requestBean.setUploadCallback(processCallback);
        requestBean.setCallback(requestCallback);
        if (mRequestInterceptorList != null) {
            for (int i = 0; i < mRequestInterceptorList.size(); i++) {
                if (mRequestInterceptorList.get(i).onIntercept(requestBean.getWhat(), requestBean)) {
                    if (requestCallback != null) {
                        requestCallback.onCancel(requestBean.getWhat());
                    }
                    return false;
                }
            }
        }
        mLoadingRequestMap.put(requestBean.getKey(), requestBean);

        LogUtils.d(TAG, "Request in " + requestBean.getRequestType().toString() + " queue - " + requestBean.getModuleTag() +
                "(what:" + requestBean.getWhat() + ")" + "\r\n- url: " +
                requestBean.getUrl() + "\r\n- params: " + getParamsStr(requestBean) +
                "\r\n- Cookies: " + getCookiesLog());
        mRequestManagerImpl.setUploadRequest(requestBean, getUploadListener(requestBean, processCallback),
                getResponseListener(requestBean, requestCallback));
        return true;
    }

    private static void addGlobalParams(@NonNull RequestBean requestBean) {
        if (requestBean == null || requestBean.getParams() == null) {
            return;
        }
        if (!requestBean.isIgnoreGlobalParams() && mGlobalRequestParams != null && mGlobalRequestParams.size() > 0) {
            requestBean.getParams().putAll(mGlobalRequestParams);
        }
        if (!requestBean.isIgnoreDynamicParams() && mDynamicParamBuilder != null) {
            HashMap<String, String> dynamicParams = mDynamicParamBuilder.build();
            if (dynamicParams != null) {
                requestBean.getParams().putAll(dynamicParams);
            }
        }
    }

    /**
     * 数据回调监听
     *
     * @param requestBean
     * @param callback
     * @return
     */
    public static <T extends DataResponseCallback>
    IResponseListener.OnResponseListener getResponseListener(final RequestBean requestBean,
                                                             final T callback) {
        return new IResponseListener.OnResponseListener() {
            @Override
            public void onStart(int what) {
                LogUtils.d(TAG, "Response onStart in " + requestBean.getRequestType().toString()
                        + " queue - " + requestBean.getModuleTag() +
                        "(what:" + what + ")" + "\r\n- url: " + requestBean.getUrl() +
                        "\r\n- Cookies: " + getCookiesLog());
            }

            @Override
            public void onSucceed(int what, Response response) {
                LogUtils.d(TAG, "Response onSucceed in " + requestBean.getRequestType().toString()
                        + " queue - " + requestBean.getModuleTag() +
                        "(what:" + what + ")" + "\r\n- url: " + requestBean.getUrl() +
                        "\r\n- Cookies: " + getCookiesLog() +
                        "\r\n- response: " + getResponseDataLog(response));
                if (mLoadingRequestMap != null && mLoadingRequestMap.containsKey(requestBean.getKey())) {
                    RequestBean loadingRequestBean = mLoadingRequestMap.remove(requestBean.getKey());
                    loadingRequestBean.setResponse(response);
                    if (mResponseInterceptorList != null) {
                        for (int i = 0; i < mResponseInterceptorList.size(); i++) {
                            if (mResponseInterceptorList.get(i).onIntercept(what, loadingRequestBean, response)) {
                                return;
                            }
                        }
                    }
                }
                if (callback != null) {
                    callback.onResponse(what, response);
                }
            }

            @Override
            public void onFailed(int what, Response response) {
                LogUtils.d(TAG, "Response onFailed in " + requestBean.getRequestType().toString()
                        + " queue - " + requestBean.getModuleTag() +
                        "(what:" + what + ")" + "\r\n- url: " + requestBean.getUrl() +
                        "\r\n- Cookies: " + getCookiesLog() +
                        "\r\n- response: " + getResponseDataLog(response));
                if (mLoadingRequestMap != null && mLoadingRequestMap.containsKey(requestBean.getKey())) {
                    RequestBean loadingRequestBean = mLoadingRequestMap.remove(requestBean.getKey());
                    loadingRequestBean.setResponse(response);
                    if (mResponseInterceptorList != null) {
                        for (int i = 0; i < mResponseInterceptorList.size(); i++) {
                            if (mResponseInterceptorList.get(i).onIntercept(what, loadingRequestBean, response)) {
                                return;
                            }
                        }
                    }
                }
                Exception exception = response.getException();
                if (callback != null && !callback.onFail(what, exception, response)) {
                    defaultDeduceErrorResponse(exception);
                }
            }

            @Override
            public void onFinish(int what) {
                LogUtils.d(TAG, "Response onFinish in " + requestBean.getRequestType().toString()
                        + " queue - " + requestBean.getModuleTag() +
                        "(what:" + what + ")" + "\r\n- url: " + requestBean.getUrl() +
                        "\r\n- Cookies: " + getCookiesLog());
                if (mLoadingRequestMap != null && mLoadingRequestMap.containsKey(requestBean.getKey())) {
                    mLoadingRequestMap.remove(requestBean.getKey());
                }
            }
        };
    }

    /**
     * 下载回调监听
     *
     * @param requestBean
     * @param callback
     * @return
     */
    public static IResponseListener.OnDownloadListener getDownloadListener(
            final RequestBean requestBean, final DownloadCallback callback) {
        return new IResponseListener.OnDownloadListener() {
            private int logProgress = -1;

            @Override
            public void onDownloadError(int what, Exception exception) {
                LogUtils.d(TAG, "Response onDownloadError in " + requestBean.getRequestType().toString()
                        + " queue - " + requestBean.getModuleTag() +
                        "(what:" + what + ")" + "\r\n- exception: " + exception.toString());
                if (mLoadingRequestMap != null && mLoadingRequestMap.containsKey(requestBean.getKey())) {
                    mLoadingRequestMap.remove(requestBean.getKey());
                }
                if (callback != null && !callback.onError(what, exception)) {
                    defaultDeduceErrorResponse(exception);
                }
            }

            @Override
            public void onStart(int what, boolean isResume, long rangeSize, Map<String,
                    List<String>> responseHeaders, long allCount) {
                LogUtils.d(TAG, "Response onStart in " + requestBean.getRequestType().toString()
                        + " queue - " + requestBean.getModuleTag() +
                        "(what:" + what + ")" + "\r\n- url: " + requestBean.getUrl() +
                        "\r\n- isResume: " + isResume +
                        "\r\n- rangeSize: " + rangeSize +
                        "\r\n- allCount: " + allCount +
                        "\r\n- Cookies: " + getCookiesLog());
                if (callback != null) {
                    callback.onStart(what, isResume, rangeSize, responseHeaders, allCount);
                }
            }

            @Override
            public void onProgress(int what, int progress, long fileCount, long speed) {
                if (progress != logProgress) {
                    LogUtils.d(TAG, "Response onProgress in " + requestBean.getRequestType().toString()
                            + " queue - " + requestBean.getModuleTag() +
                            "(what:" + what + ")" + "\r\n- progress: " + progress + ",fileCount: "
                            + fileCount + ",speed: " + speed);
                    logProgress = progress;
                }
                if (callback != null) {
                    callback.onProgress(what, progress, fileCount, speed);
                }
            }

            @Override
            public void onFinish(int what, String filePath) {
                LogUtils.d(TAG, "Response onFinish in " + requestBean.getRequestType().toString()
                        + " queue - " + requestBean.getModuleTag() +
                        "(what:" + what + ")" + "\r\n- filePath: " + filePath);
                if (mLoadingRequestMap != null && mLoadingRequestMap.containsKey(requestBean.getKey())) {
                    mLoadingRequestMap.remove(requestBean.getKey());
                }
                if (callback != null) {
                    callback.onFinish(what, filePath);
                }
            }

            @Override
            public void onCancel(int what) {
                LogUtils.d(TAG, "Response onCancel in " + requestBean.getRequestType().toString()
                        + " queue - " + requestBean.getModuleTag() +
                        "(what:" + what + ")");
                if (mLoadingRequestMap != null && mLoadingRequestMap.containsKey(requestBean.getKey())) {
                    mLoadingRequestMap.remove(requestBean.getKey());
                }
                if (callback != null) {
                    callback.onCancel(what);
                }
            }
        };
    }

    /**
     * 上传回调监听
     *
     * @param callback
     * @return
     */
    public static IResponseListener.OnUploadListener getUploadListener(final RequestBean requestBean,
                                                                       final UploadCallback callback) {
        return new IResponseListener.OnUploadListener() {
            private int logProgress = -1;

            @Override
            public void onStart(int what, UploadRequestBean.FileBean fileBean) {
                LogUtils.d(TAG, "Response onStart in " + requestBean.getRequestType().toString()
                        + " queue - " + requestBean.getModuleTag() +
                        "(what:" + what + ")" + "\r\n- url: " + requestBean.getUrl() +
                        "\r\n- Cookies: " + getCookiesLog());
                if (callback != null) {
                    callback.onStart(what, fileBean);
                }
            }

            @Override
            public void onCancel(int what, UploadRequestBean.FileBean fileBean) {
                LogUtils.d(TAG, "Response onCancel in " + requestBean.getRequestType().toString()
                        + " queue - " + requestBean.getModuleTag() +
                        "(what:" + what + ")");
                if (callback != null) {
                    callback.onCancel(what, fileBean);
                }
            }

            @Override
            public void onProgress(int what, UploadRequestBean.FileBean fileBean, int progress) {
                if (progress != logProgress) {
                    LogUtils.d(TAG, "Response onProgress in " + requestBean.getRequestType().toString()
                            + " queue - " + requestBean.getModuleTag() +
                            "(what:" + what + ")" + "\r\n- progress: " + progress);
                    logProgress = progress;
                }
                if (callback != null) {
                    callback.onProgress(what, fileBean, progress);
                }
            }

            @Override
            public void onFinish(int what, UploadRequestBean.FileBean fileBean) {
                LogUtils.d(TAG, "Response onFinish in " + requestBean.getRequestType().toString()
                        + " queue - " + requestBean.getModuleTag() +
                        "(what:" + what + ")");
                if (callback != null) {
                    callback.onFinish(what, fileBean);
                }
            }

            @Override
            public void onError(int what, UploadRequestBean.FileBean fileBean, Exception exception) {
                LogUtils.d(TAG, "Response onError in " + requestBean.getRequestType().toString()
                        + " queue - " + requestBean.getModuleTag() +
                        "(what:" + what + ")" + "\r\n- exception: " + exception.toString());
                if (callback != null && !callback.onError(what, fileBean, exception)) {
                    defaultDeduceErrorResponse(exception);
                }
            }
        };
    }

    private static void defaultDeduceErrorResponse(Exception exception) {
        if (exception == null || TextUtils.isEmpty(exception.getMessage())) {
            return;
        }
        if (exception instanceof ConnectException) {
            Toast.makeText(mApplicationContext, mApplicationContext.getString(R.string.tool_network_err),
                    Toast.LENGTH_SHORT).show();
        } else if (exception instanceof MessageException) {
            Toast.makeText(mApplicationContext, exception.toString(),
                    Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(mApplicationContext, mApplicationContext.getString(R.string.tool_server_err),
                    Toast.LENGTH_SHORT).show();
        }
    }

    // 根据sign标识中断对应网络请求
    public static void cancelBySign(Object sign) {
        mRequestManagerImpl.cancelBySign(sign);
    }

    // 中断所有网络请求
    public static void cancelAll() {
        mRequestManagerImpl.cancelAll();
        mLoadingRequestMap = new HashMap<>();
    }

    //获取正在进行中的网络请求数
    public static int getLoadingRequestCount() {
        return mLoadingRequestMap == null ? 0 : mLoadingRequestMap.size();
    }

    //获取所有正在进行中的网络请求
    public static Map<String, RequestBean> getAllLoadingRequest() {
        return mLoadingRequestMap;
    }

    public static String getSessionId() {
        return mRequestManagerImpl.getSessionId("main");
    }

    public static void setSessionId(String sessionId) {
        mRequestManagerImpl.setSessionId("main", sessionId);
    }

    public static Map<String, String> getLastSessionCookie() {
        return mRequestManagerImpl.getLastSessionCookie();
    }

    public String getSessionId(String sysTag) {
        return mRequestManagerImpl.getSessionId(sysTag);
    }

    public void setSessionId(String sysTag, String sessionId) {
        mRequestManagerImpl.setSessionId(sysTag, sessionId);
    }

    public static void clearCookie() {
        mRequestManagerImpl.clearCookie();
    }

    private static String getCookiesLog() {
        Map<String, String> cookies = getLastSessionCookie();
        String cookiesStr = "";
        if (cookies != null && cookies.size() > 0) {
            Iterator<Map.Entry<String, String>> iterator = cookies.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry entry = iterator.next();
                cookiesStr += entry.getKey() + "=" + entry.getValue() + ";";
            }
            cookiesStr = cookiesStr.substring(0, cookiesStr.length() - 1);
        }
        return cookiesStr;
    }

    public static String buildGetUrl(String url, HashMap<String, String> params) {
        if (params == null || params.size() < 1) {
            return url;
        }
        StringBuilder urlSb = new StringBuilder();
        urlSb.append(url).append("?");
        Set<String> keySet = params.keySet();
        for (String key : keySet) {
            urlSb.append(key).append("=").append(params.get(key)).append("&");
        }
        urlSb.deleteCharAt(urlSb.length() - 1);
        return urlSb.toString();
    }
}
