package zephyr.app.frp.manager.common.enums;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * 响应码枚举：JSON 序列化为数字，前端 ApiUtils 以 200 判定成功。
 * 需要新码时在此扩展，避免业务代码散写数字。
 *
 * @author BREEZE
 */
public enum AppResponseCode {
    SUCCESS(200, "请求成功"),
    REDIRECTION(302, "重定向"),
    BAD_REQUEST(400, "参数不合法"),
    UNAUTHORIZED(401, "未登录或登录已失效"),
    FORBIDDEN(403, "无权限访问"),
    NOT_FOUND(404, "资源不存在"),
    CONFLICT(409, "当前状态不允许该操作"),
    TOO_MANY_REQUESTS(429, "请求过于频繁"),
    FAIL(500, "请求失败");

    @JsonValue
    private final int code;

    private final String description;

    AppResponseCode(int code, String description) {
        this.code = code;
        this.description = description;
    }

    /** 数字响应码（与 HTTP 状态码一致的语义） */
    public int getCode() {
        return code;
    }

    /** 默认中文描述，用于未指定提示语时兜底 */
    public String getDescription() {
        return description;
    }
}
