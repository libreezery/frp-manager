package zephyr.app.frp.manager.common.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import zephyr.app.frp.manager.common.dto.AppResponse;
import zephyr.app.frp.manager.common.enums.AppResponseCode;

/**
 * 全局异常处理：把异常统一收敛成 AppResponse。
 * 1) BizException：业务可预期错误，HTTP 状态与业务码保持一致（如 401/409）；
 * 2) MaxUploadSizeExceededException：上传超限 → 400 + 可读提示；
 * 3) 其余 Exception：记日志 + 返回 500，不把堆栈暴露给前端。
 *
 * @author BREEZE
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** 业务异常：按异常自带的响应码返回 */
    @ExceptionHandler(BizException.class)
    public ResponseEntity<AppResponse<Object>> handleBiz(BizException ex) {
        final AppResponse<Object> body = AppResponse.response(ex.getCode(), ex.getMessage(), null);
        return ResponseEntity.status(toHttpStatus(ex.getCode())).body(body);
    }

    /** 上传文件超过 spring.servlet.multipart 限制：给可读提示，不报 500 */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<AppResponse<Object>> handleUploadTooLarge(MaxUploadSizeExceededException ex) {
        log.warn("上传文件超过大小限制: {}", ex.getMessage());
        final AppResponse<Object> body = AppResponse.response(AppResponseCode.BAD_REQUEST,
                "上传文件过大，请确认上传的是 frp 可执行文件（单个约 20 MB），可在 application.properties 里调整上限", null);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    /** 兜底异常：避免异常详情外泄，同时保留服务端排障信息 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<AppResponse<Object>> handleOther(Exception ex) {
        log.error("接口处理失败", ex);
        final AppResponse<Object> body =
                AppResponse.response(AppResponseCode.FAIL, "服务处理异常，请查看后端日志", null);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }

    /** 业务码 → HTTP 状态；未匹配的按 400 处理（前端只需 401 用于清登录态） */
    private HttpStatus toHttpStatus(AppResponseCode code) {
        switch (code) {
            case UNAUTHORIZED:
                return HttpStatus.UNAUTHORIZED;
            case FORBIDDEN:
                return HttpStatus.FORBIDDEN;
            case NOT_FOUND:
                return HttpStatus.NOT_FOUND;
            case CONFLICT:
                return HttpStatus.CONFLICT;
            case TOO_MANY_REQUESTS:
                return HttpStatus.TOO_MANY_REQUESTS;
            case FAIL:
                return HttpStatus.INTERNAL_SERVER_ERROR;
            default:
                return HttpStatus.BAD_REQUEST;
        }
    }
}
