package com.pine.app.lib.mqtt.framework;

/**
 * MQTT 应答数据
 * <p>
 * 对端处理请求后通过 MqttHelper.reply 回复的数据封装，序列化为 JSON 后经 MQTT 发布；
 * 请求方收到应答后由 MqttHelper.onReplyMsg 解析，并按 success 分发回调：
 * success 为 true 时回调 onReply(mode)，否则回调 onFail(code)。
 * </p>
 *
 * @param <T> 应答业务数据类型
 */
public class ReplyData<T> {
    /**
     * 应答是否成功：true 时回调 onReply(mode)，false 时回调 onFail(code)
     */
    private boolean success;
    /**
     * 应答结果码，用于标识失败/错误类型，如参数非法时置为 MqttRespond.ERR_PARAM_ILLEGAL
     */
    private int code;
    /**
     * 应答描述信息，默认为空字符串
     */
    private String message;
    /**
     * 应答方基础参数，由 AcceptActionRegistry 在回复前从配置中自动补全
     */
    private BaseParams baseParams;

    /**
     * 应答时间戳（毫秒），发送前由 MqttHelper.reply 刷新为当前系统时间
     */
    private long replyTime;

    /**
     * 应答业务数据
     */
    private T mode;

    /**
     * 私有构造，禁止外部直接实例化，统一通过 {@link #build} 方法创建
     */
    private ReplyData() {
    }

    /**
     * 构建应答数据的工厂方法
     * <p>
     * 默认将 message 置为空字符串，其余字段保持默认值（success=false、code=0），
     * 由调用方按实际处理结果填充。
     * </p>
     *
     * @param mode 应答业务数据
     * @param <T>  应答业务数据类型
     * @return 应答数据实例
     */
    public static <T> ReplyData build(T mode) {
        ReplyData<T> entity = new ReplyData<>();
        entity.message = "";
        entity.mode = mode;
        return entity;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public int getCode() {
        return code;
    }

    public void setCode(int code) {
        this.code = code;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public BaseParams getBaseParams() {
        return baseParams;
    }

    public void setBaseParams(BaseParams baseParams) {
        this.baseParams = baseParams;
    }

    public T getMode() {
        return mode;
    }

    public void setMode(T mode) {
        this.mode = mode;
    }

    public long getReplyTime() {
        return replyTime;
    }

    public void setReplyTime(long replyTime) {
        this.replyTime = replyTime;
    }

    /**
     * 转为可读字符串，用于日志输出与问题排查
     */
    @Override
    public String toString() {
        return "ReplyData{" +
                "success=" + success +
                ", code=" + code +
                ", message='" + message + '\'' +
                ", baseParams=" + baseParams +
                ", replyTime=" + replyTime +
                ", mode=" + mode +
                '}';
    }
}
