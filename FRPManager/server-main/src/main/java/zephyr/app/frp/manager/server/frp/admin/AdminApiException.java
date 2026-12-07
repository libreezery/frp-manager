package zephyr.app.frp.manager.server.frp.admin;

/**
 * 调用 frps 面板接口失败。
 *
 * 为什么单独一个异常：面板连不上是「正常运行中可能发生」的情况（frps 刚重启、面板没开、密码改了），
 * 不该变成 500 让前端弹错误框；由 {@code MonitorService} 捕获后翻译成页面上的提示。
 *
 * @author BREEZE
 */
public class AdminApiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** HTTP 状态码；0 表示网络层失败（连不上 / 超时） */
    private final int status;

    public AdminApiException(String message, int status) {
        super(message);
        this.status = status;
    }

    public AdminApiException(String message, int status, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }
}
