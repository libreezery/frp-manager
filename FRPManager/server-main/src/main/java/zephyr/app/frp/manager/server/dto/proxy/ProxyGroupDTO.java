package zephyr.app.frp.manager.server.dto.proxy;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 代理总览的一组：一套 frpc 配置 + 它下面的代理列表。
 *
 * 为什么按配置分组：代理属于「某一份 frpc 配置」，多套配置并行后
 * 只有按配置分组才不会把不同客户端的同名代理混在一起。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProxyGroupDTO {

    private long profileId;

    private String profileName;

    /** 该配置当前是否有进程在跑 */
    private boolean running;

    private Long pid;

    private String configPath;

    private boolean configExists;

    /** 配置里读出的代理列表（读不到时为空并带 warning） */
    @Builder.Default
    private List<ProxyRowDTO> proxies = new ArrayList<>();

    private int proxyCount;

    /** 读不到代理时的提示（如配置不存在、格式不支持摘要） */
    private String hint;
}
