package zephyr.app.frp.manager.server.dto.proxy;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 代理总览里的一行（来自某套 frpc 配置的 proxies 条目）。
 *
 * 说明：这里只做展示，行内没有配置 id 之外的归属信息——
 * 归属由外层的 {@link ProxyGroupDTO} 表达，避免每行重复档案名。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProxyRowDTO {

    private String name;

    /** tcp / udp / http / https / stcp / xtcp / sudp / tcpmux */
    private String type;

    private String localIP;

    private Object localPort;

    /** tcp/udp 类有值 */
    private Object remotePort;

    /** 域名（多个以逗号分隔），http/https/tcpmux 有值 */
    private String customDomains;

    private String remark;
}
