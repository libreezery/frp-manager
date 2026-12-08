package zephyr.app.frp.manager.server.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 远程 frps 面板（对应表 frp_remote_panel）。
 *
 * 为什么需要：frps 不一定跑在管理台这台机器上——常见做法是服务器上 docker 起 frps，
 * 管理台只是「另一台机器上的控制台」。这种场景下没有本地运行实例、也没有本地配置文件可读，
 * 只能让用户直接告诉管理台「面板在哪、账号是什么」，再用同一套面板 API 取监控。
 *
 * 凭据说明：面板账号密码照旧只存服务端、只用于建请求，**任何 DTO 都不回传明文**。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FrpRemotePanel {

    private Long id;

    /** 便于识别的名字（如「阿里云 HK」「公司内网 frps」），全局唯一 */
    private String name;

    /** 面板地址：服务器 IP 或域名（不要填 0.0.0.0，那是本机监听地址） */
    private String host;

    /** 面板端口（frps 配置里的 webServer.port） */
    private int port;

    /** 面板是否走 https（frps 配了 [webServer.tls] 时为 true） */
    private boolean tls;

    /** 面板登录用户名，可为空（frp 允许匿名面板） */
    private String username;

    /** 面板登录密码（明文入库，只走服务端） */
    private String password;

    private String remark;

    private Long createdAt;

    private Long updatedAt;
}
