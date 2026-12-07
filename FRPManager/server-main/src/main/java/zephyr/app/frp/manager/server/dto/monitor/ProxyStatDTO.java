package zephyr.app.frp.manager.server.dto.monitor;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * frps 面板返回的一条代理运行状态（来自 GET /api/proxy/{type}）。
 *
 * 字段直接对应 frp 的 ProxyStatsInfo，只挑管理台用得到的：
 * 在线状态、当前连接数、今日流量、起停时间，外加代理自身的关键配置（远端端口/域名）。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProxyStatDTO {

    private String name;

    /** tcp / udp / http / https / stcp / xtcp / sudp / tcpmux，来自请求的类型（面板不返回） */
    private String type;

    /** online / offline，面板原值 */
    private String status;

    private boolean online;

    /** 当前连接数 */
    private long curConns;

    /** 今日入流量（字节） */
    private long todayTrafficIn;

    /** 今日出流量（字节） */
    private long todayTrafficOut;

    /** 最近启动时间（面板原样字符串，可能为空） */
    private String lastStartTime;

    /** 最近关闭时间（面板原样字符串，可能为空） */
    private String lastCloseTime;

    /** 客户端版本（老版本面板可能不返回） */
    private String clientVersion;

    /** tcp/udp 系代理的远端端口（来自 conf，可能为 null） */
    private Object remotePort;

    /** http/https/tcpmux 的域名，多个以逗号分隔 */
    private String customDomains;
}
