package com.pine.tool.router.impl.arouter.manager;

import static com.pine.tool.router.RouterCommandType.TYPE_DATA_COMMAND;
import static com.pine.tool.router.RouterCommandType.TYPE_OP_COMMAND;
import static com.pine.tool.router.RouterCommandType.TYPE_UI_COMMAND;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.Toast;

import com.alibaba.android.arouter.facade.Postcard;
import com.alibaba.android.arouter.facade.callback.NavigationCallback;
import com.alibaba.android.arouter.launcher.ARouter;
import com.alibaba.android.arouter.utils.Consts;
import com.pine.tool.R;
import com.pine.tool.router.IRouterCallback;
import com.pine.tool.router.IRouterManager;
import com.pine.tool.router.RouterException;
import com.pine.tool.router.RouterManager;
import com.pine.tool.router.annotation.ARouterRemoteAction;
import com.pine.tool.router.impl.arouter.ARouterBundleRemote;
import com.pine.tool.util.AppUtils;
import com.pine.tool.util.LogUtils;

import java.io.File;
import java.util.HashMap;
import java.util.List;

/**
 * Created by tanghongfeng on 2019/2/21
 */

public class ARouterManager implements IRouterManager {
    private final String TAG = LogUtils.makeLogTag(this.getClass());

    // 当前 APK 安装标记在路由缓存 SP 中的存储 KEY
    private static final String SP_KEY_APK_MARK = "sp_key_apk_mark";

    private static HashMap<String, String> mBundleActionMap = new HashMap<>();
    private static volatile ARouterManager mInstance;

    private ARouterManager() {

    }

    public synchronized static ARouterManager getInstance() {
        if (mInstance == null) {
            mInstance = new ARouterManager();
        }
        return mInstance;
    }

    @Override
    public void init(Application application, List<String> commandClassNameList) {
        initARouter();

        for (int i = 0; i < commandClassNameList.size(); i++) {
            try {
                Class<?> clazz = Class.forName(commandClassNameList.get(i));
                ARouterRemoteAction routerRemoteAction = clazz.getAnnotation(ARouterRemoteAction.class);
                if (routerRemoteAction != null) {
                    mBundleActionMap.put(routerRemoteAction.Key(), routerRemoteAction.RemoteAction());
                }
            } catch (ClassNotFoundException e) {
                e.printStackTrace();
            }
        }
        LogUtils.d(TAG, "init bundle action map:" + mBundleActionMap);
    }

    @Override
    public void init(Application application, HashMap<String, String> bundlePathMap) {
        initARouter();
        mBundleActionMap = bundlePathMap;
        LogUtils.d(TAG, "init bundle action map:" + mBundleActionMap);
    }

    /**
     * 初始化 ARouter
     * <p>
     * 仅在 APK 安装标记发生变化（首次启动、重新安装或升级）时清空 ARouter 的路由表缓存，
     * 防止非调试构建复用旧缓存导致新增模块路由无法注册（跨模块调用报 “bundle(xxx) no valid”）；
     * 标记未变化时直接复用缓存，避免每次启动都重新扫描路由表。
     * </p>
     */
    private void initARouter() {
        if (AppUtils.isApkDebuggable(AppUtils.getApplication())) {
            ARouter.openLog();
            ARouter.openDebug();
        }
        try {
            Context context = AppUtils.getApplication();
            SharedPreferences sp = context.getSharedPreferences(Consts.AROUTER_SP_CACHE_KEY, Context.MODE_PRIVATE);
            String apkMark = resolveApkMark(context);
            if (TextUtils.isEmpty(apkMark) || !TextUtils.equals(apkMark, sp.getString(SP_KEY_APK_MARK, ""))) {
                // 安装标记缺失、首次记录或已变化：清理旧缓存并记录新标记
                sp.edit().clear().putString(SP_KEY_APK_MARK, apkMark).commit();
            }
        } catch (Exception e) {
            LogUtils.w(TAG, "check arouter route cache fail:" + e);
        }
        ARouter.init(AppUtils.getApplication());
    }

    /**
     * 生成当前 APK 的安装标记
     * <p>
     * 以 versionCode、包安装时间（lastUpdateTime）与 APK 文件最后修改时间拼接为安装标记，
     * 任何一次重新安装或升级都会改变该标记。
     * </p>
     *
     * @param context 应用上下文
     * @return 安装标记；获取失败时返回空串（调用方按需清理处理）
     */
    private String resolveApkMark(Context context) {
        String mark = "";
        try {
            PackageInfo packageInfo = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            long apkTime = 0L;
            if (context.getApplicationInfo() != null) {
                File apkFile = new File(context.getApplicationInfo().sourceDir);
                apkTime = apkFile.exists() ? apkFile.lastModified() : 0L;
            }
            mark = packageInfo.versionCode + "_" + packageInfo.lastUpdateTime + "_" + apkTime;
        } catch (Exception e) {
            LogUtils.w(TAG, "resolveApkMark fail for exception:" + e);
        }
        return mark;
    }

    @Override
    public void callCommand(final Context context, final String bundleKey, final String commandType, String commandName,
                            Bundle args, final IRouterCallback callback) {
        if (!checkBundleValidity(bundleKey, commandType, context, callback)) {
            return;
        }
        ARouterBundleRemote routerService = ((ARouterBundleRemote) ARouter.getInstance().build(mBundleActionMap.get(bundleKey))
                .navigation(context, new NavigationCallback() {
                    @Override
                    public void onFound(Postcard postcard) {
                        LogUtils.d(TAG, "callOpCommand path:'" + postcard.getPath() + "'onFound");
                    }

                    @Override
                    public void onLost(Postcard postcard) {
                        LogUtils.d(TAG, "callOpCommand path:'" + postcard.getPath() + "'onLost");
                        if (callback != null && !callback.onFail(IRouterManager.FAIL_CODE_LOST, "onLost")) {
                            onCommandFail(commandType, context, IRouterManager.FAIL_CODE_LOST, "onLost");
                        }
                    }

                    @Override
                    public void onArrival(Postcard postcard) {
                        LogUtils.d(TAG, "callOpCommand path:'" + postcard.getPath() + "'onArrival");
                    }

                    @Override
                    public void onInterrupt(Postcard postcard) {
                        LogUtils.d(TAG, "callOpCommand path:'" + postcard.getPath() + "'onInterrupt");
                        if (callback != null && !callback.onFail(IRouterManager.FAIL_CODE_INTERRUPT, "onInterrupt")) {
                            onCommandFail(commandType, context, IRouterManager.FAIL_CODE_INTERRUPT, "onInterrupt");
                        }
                    }
                }));
        if (routerService != null) {
            routerService.call(context, commandName, args, callback);
        }
    }

    @Override
    public <R> R callCommandDirect(final Context context, final String bundleKey, final String commandType,
                                   String commandName, Bundle args) throws RouterException {
        if (!checkBundleValidity(bundleKey, commandType, context, null)) {
            throw new RouterException("bundle(" + bundleKey + ") no valid");
        }
        ARouterBundleRemote routerService = ((ARouterBundleRemote) ARouter.getInstance().build(mBundleActionMap.get(bundleKey))
                .navigation(context, null));
        if (routerService != null) {
            return (R) routerService.callDirect(context, commandName, args);
        }
        throw new RouterException("bundle(" + bundleKey + ") no valid");
    }

    private boolean checkBundleValidity(final String bundleKey, final String commandType, final Context context,
                                        final IRouterCallback callback) {
        if (TextUtils.isEmpty(mBundleActionMap.get(bundleKey))) {
            LogUtils.releaseLog(TAG, "remote action is null");
            if (callback != null && !callback.onFail(IRouterManager.FAIL_CODE_INVALID,
                    context.getString(R.string.tool_remote_action_empty))) {
                onCommandFail(commandType, context, IRouterManager.FAIL_CODE_INVALID,
                        context.getString(R.string.tool_remote_action_empty));
            }
            return false;
        }
        if (!RouterManager.isBundleEnable(bundleKey)) {
            LogUtils.releaseLog(TAG, bundleKey + " is not opened");
            if (callback != null && !callback.onFail(IRouterManager.FAIL_CODE_INVALID,
                    context.getString(R.string.tool_bundle_not_open))) {
                onCommandFail(commandType, context, IRouterManager.FAIL_CODE_INVALID,
                        context.getString(R.string.tool_bundle_not_open));
            }
            return false;
        }
        return true;
    }

    private void onCommandFail(String commandType, Context context, int failCode, String message) {
        switch (commandType) {
            case TYPE_UI_COMMAND:
                if (!TextUtils.isEmpty(message)) {
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
                }
                break;
            case TYPE_DATA_COMMAND:
                if (!TextUtils.isEmpty(message)) {
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
                }
                break;
            case TYPE_OP_COMMAND:
                if (!TextUtils.isEmpty(message)) {
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
                }
                break;
        }
    }
}
