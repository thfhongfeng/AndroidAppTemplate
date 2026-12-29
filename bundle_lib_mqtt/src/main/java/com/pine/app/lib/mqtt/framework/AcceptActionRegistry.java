package com.pine.app.lib.mqtt.framework;

import android.text.TextUtils;

import androidx.annotation.NonNull;

import com.google.gson.reflect.TypeToken;
import com.pine.app.lib.mqtt.BuildConfig;
import com.pine.app.lib.mqtt.framework.listener.MqttListener;
import com.pine.tool.util.LogUtils;
import com.pine.tool.util.type.GsonFactory;

import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MQTT 动作接收注册中心
 * <p>
 * 扫描业务服务类中标注 {@link AcceptAction} 的方法，并向 {@link MqttHelper} 注册监听器；
 * 收到对应 action 的请求后通过反射调用目标方法，若方法返回 {@link ReplyData}
 * 则自动补全基础参数并回复响应。
 * </p>
 */
public class AcceptActionRegistry {
    private final String TAG = this.getClass().getSimpleName();

    /**
     * 命令(action)到处理器的映射
     * <p>
     * 外层 key 为 acceptAction，内层 key 为 tag，value 为封装目标方法的 MethodHandler。
     * </p>
     */
    private final ConcurrentHashMap<String, ConcurrentHashMap<String, MethodHandler>> mHandlerMap = new ConcurrentHashMap<>();


    /**
     * 注册服务对象中所有带 {@link AcceptAction} 注解的方法
     * <p>
     * 实现要点：
     * 1. 每次注册先清空旧映射，避免重复注册残留
     * 2. tag 未配置时默认取服务类简单类名，同一 action 下相同 tag 只保留先注册的方法
     * 3. 为每个方法向 MqttHelper 注册持久监听器，收到消息后反射调用目标方法
     * 4. 方法返回 {@link ReplyData} 时自动填充 BaseParams 并回复请求方
     * </p>
     *
     * @param service 业务服务对象（包含 AcceptAction 注解方法）
     * @param helper  MQTT 帮助类，用于注册监听与发送回复
     * @param config  MQTT 配置，用于补全回复的基础参数
     */
    public void register(Object service, @NonNull MqttHelper helper, @NonNull MqttConfig config) {
        LogUtils.d(TAG, "Mqtt register all acceptAction in class:" + service + ", config:" + config);
        if (service == null || helper == null) {
            LogUtils.w(TAG, "Mqtt action acceptor register fail: service or helper is null");
            return;
        }
        mHandlerMap.clear();
        // 遍历服务类声明的所有方法，筛选带 AcceptAction 注解的方法
        for (Method method : service.getClass().getDeclaredMethods()) {
            if (method.isAnnotationPresent(AcceptAction.class)) {
                AcceptAction annotation = method.getAnnotation(AcceptAction.class);
                // tag 为空时默认取服务类简单类名
                String tag = annotation.tag();
                if (TextUtils.isEmpty(tag)) {
                    tag = service.getClass().getSimpleName();
                }
                String acceptAction = annotation.acceptAction();
                MethodHandler handler = new MethodHandler(service, method);
                // 同一 action 下相同 tag 已存在时跳过，避免覆盖先注册的方法
                ConcurrentHashMap<String, MethodHandler> map = mHandlerMap.get(acceptAction);
                if (map == null) {
                    map = new ConcurrentHashMap<>();
                    mHandlerMap.put(acceptAction, map);
                }
                if (map.containsKey(tag)) {
                    continue;
                }
                map.put(tag, handler);
                if (BuildConfig.DEBUG) {
                    LogUtils.d(TAG, "Mqtt register acceptAction(tag):" + acceptAction + "(" + tag + ")"
                            + " for method:" + method.getName());
                }
                final String myTag = tag;
                // 为当前方法注册持久监听器，收到对应 action 的消息时触发回调
                helper.listen(myTag, acceptAction, new MqttListener.IMqttListener<String>() {
                    // 收到消息后按 tag 取出对应处理器并反射调用
                    @Override
                    public void onReceive(Topic topic, String data) {
                        ConcurrentHashMap<String, MethodHandler> map = mHandlerMap.get(acceptAction);
                        if (map == null) {
                            return;
                        }
                        MethodHandler handler = map.get(myTag);
                        if (handler != null) {
                            try {
                                Object ret = handler.invoke(topic, data);
                                // 返回 ReplyData 时补全基础参数并回复请求方
                                if (ret != null && ret instanceof ReplyData) {
                                    ReplyData replyData = (ReplyData) ret;
                                    if (config != null) {
                                        replyData.setBaseParams(config.getBaseParams());
                                    }
                                    helper.reply(topic, replyData);
                                }
                            } catch (Exception e) {
                                LogUtils.e(TAG, "Mqtt onReceive by MethodHandler fail:" + e);
                                e.printStackTrace();
                            }
                        }
                    }
                });
            }
        }
    }

    /**
     * 方法处理器
     * <p>
     * 封装注解所在的目标对象与 Method，负责参数适配、反射调用与泛型解析。
     * </p>
     */
    private static class MethodHandler {
        private final Object target;
        private final Method method;

        /**
         * 构造函数，保存目标对象与方法，并开放私有方法访问权限
         *
         * @param target 目标服务对象
         * @param method 带 AcceptAction 注解的方法
         */
        MethodHandler(Object target, Method method) {
            this.target = target;
            this.method = method;
            this.method.setAccessible(true); // 允许访问私有方法
        }

        /**
         * 反射调用目标方法
         * <p>
         * 参数约定：第一个参数固定传入 {@link Topic}，第二个参数（可选）按方法声明的泛型类型
         * 由 JSON 反序列化得到。
         * </p>
         *
         * @param topic 收到消息的主题信息
         * @param data  收到消息的原始 JSON 数据
         * @return 目标方法返回值，void 方法返回 null
         * @throws Exception 反射调用异常
         */
        Object invoke(Topic topic, String data) throws Exception {
            // 自动适配参数类型
            Class<?>[] paramTypes = method.getParameterTypes();
            if (paramTypes.length < 1) {
                return null;
            }
            Object[] convertedArgs = new Object[paramTypes.length];
            convertedArgs[0] = topic;
            if (paramTypes != null && paramTypes.length > 1) {
                // 解析第二个参数的真实泛型类型
                Type paramType = method.getGenericParameterTypes()[1];
                try {
                    convertedArgs[1] = parseDynamicType(data, paramType);
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
            // 执行方法并获取返回值
            Object result = method.invoke(target, convertedArgs);

            // 处理void方法的特殊情况
            return method.getReturnType() == void.class ? null : result;
        }

        /**
         * 动态类型解析器，将 JSON 数据解析为目标参数类型
         * <p>
         * 实现要点：
         * 1. 非泛型类型直接按原类型反序列化
         * 2. 泛型类型中的类型变量（TypeVariable）统一降级为 Object，再构造 Gson TypeToken 反序列化
         * </p>
         *
         * @param json 原始 JSON 字符串
         * @param type 方法参数声明的类型
         * @return 反序列化后的参数对象
         */
        private Object parseDynamicType(String json, Type type) {
            // 非泛型类型直接反序列化
            if (!(type instanceof ParameterizedType)) {
                return GsonFactory.createGson().fromJson(json, type);
            }

            // 处理泛型类型
            ParameterizedType pType = (ParameterizedType) type;
            Type rawType = pType.getRawType();
            Type[] typeArgs = pType.getActualTypeArguments();

            // 将泛型参数中的类型变量替换为 Object
            Type[] resolvedArgs = Arrays.stream(typeArgs)
                    .map(t -> t instanceof TypeVariable ? Object.class : t)
                    .toArray(Type[]::new);

            // 构造Gson类型标记
            Type resolvedType = TypeToken.getParameterized(
                    (Class<?>) rawType,
                    resolvedArgs
            ).getType();

            return GsonFactory.createGson().fromJson(json, resolvedType);
        }
    }
}
