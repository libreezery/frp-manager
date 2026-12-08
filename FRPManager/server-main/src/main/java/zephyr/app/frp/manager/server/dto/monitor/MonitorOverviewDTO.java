package zephyr.app.frp.manager.server.dto.monitor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 运行监控总览：frps 面板的服务器信息 + 代理运行状态 + 统计。
 *
 * 约定：**不含任何面板凭据**（user/password 只在服务端使用），前端只拿到 panelUrl。
 * available=false 时 hint 说明原因（未运行 / 未开面板 / 密码错 / 连不上），
 * 前端据此展示引导而不是空白页。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MonitorOverviewDTO {

    /** 是否成功取到面板数据 */
    private boolean available;

    /** 取不到时的原因 / 取到时为空串 */
    private String hint;

    /** 当前监控目标的类型：LOCAL（本机运行实例）/ REMOTE（远程端）；无目标时为空串 */
    private String kind;

    /** 当前查看的本机 frps 档案（REMOTE 或未选中时为空） */
    private Long profileId;

    /** 当前查看的远程端 id（LOCAL 或未选中时为空） */
    private Long remoteId;

    private String profileName;

    /** 面板地址（不含凭据），如 http://127.0.0.1:7500 */
    private String panelUrl;

    /** 全部可选监控目标（本机运行中的实例 + 已配置的远程端），供前端切换 */
    @Builder.Default
    private List<FrpsInstanceDTO> instances = new ArrayList<>();

    /** 面板 /api/serverinfo 原样数据（version / bindPort / vhostHTTPPort ...） */
    @Builder.Default
    private Map<String, Object> server = new LinkedHashMap<>();

    /** 所有类型的代理运行状态 */
    @Builder.Default
    private List<ProxyStatDTO> proxies = new ArrayList<>();

    /** 顶部统计：proxyCount / onlineCount / offlineCount / curConns / todayTrafficIn / todayTrafficOut / byType */
    @Builder.Default
    private Map<String, Object> stats = new LinkedHashMap<>();
}
