package zephyr.app.frp.manager.common.exception;

import lombok.Getter;
import zephyr.app.frp.manager.common.enums.AppResponseCode;

/**
 * 业务异常：可预期的失败（参数非法、未初始化、凭证错误等）。
 * 由 GlobalExceptionHandler 统一转成 AppResponse，业务代码只管 throw。
 * 不继承受检异常，避免层层 throws 污染签名。
 *
 * @author BREEZE
 */
@Getter
public class BizException extends RuntimeException {

    private final AppResponseCode code;

    public BizException(AppResponseCode code, String message) {
        super(message);
        this.code = code;
    }

    /** 参数类错误（400） */
    public static BizException badRequest(String message) {
        return new BizException(AppResponseCode.BAD_REQUEST, message);
    }

    /** 状态冲突（409），如「账号已初始化」 */
    public static BizException conflict(String message) {
        return new BizException(AppResponseCode.CONFLICT, message);
    }

    /** 未认证（401） */
    public static BizException unauthorized(String message) {
        return new BizException(AppResponseCode.UNAUTHORIZED, message);
    }

    /** 频率限制（429），如「登录尝试过于频繁」 */
    public static BizException tooManyRequests(String message) {
        return new BizException(AppResponseCode.TOO_MANY_REQUESTS, message);
    }
}
