package zephyr.app.frp.manager.server.frp.admin;

/**
 * 解析结果：要么拿到 {@link AdminEndpoint}，要么带一句「为什么拿不到」的原因。
 *
 * 为什么不用 Optional：前端要把原因原样展示（未开面板 / 端口没填 / 文件读不到），
 * 只说「失败」用户不知道去哪儿改。
 *
 * @author BREEZE
 */
public final class AdminEndpointProbe {

    private final AdminEndpoint endpoint;
    private final String reason;

    private AdminEndpointProbe(AdminEndpoint endpoint, String reason) {
        this.endpoint = endpoint;
        this.reason = reason;
    }

    /** 解析成功 */
    public static AdminEndpointProbe of(AdminEndpoint endpoint) {
        return new AdminEndpointProbe(endpoint, "");
    }

    /** 解析失败，附带可执行的原因 */
    public static AdminEndpointProbe missing(String reason) {
        return new AdminEndpointProbe(null, reason == null ? "无法获取面板信息" : reason);
    }

    public boolean isAvailable() {
        return endpoint != null;
    }

    public AdminEndpoint getEndpoint() {
        return endpoint;
    }

    public String getReason() {
        return reason;
    }
}
