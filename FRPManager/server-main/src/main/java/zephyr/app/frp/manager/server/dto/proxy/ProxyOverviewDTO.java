package zephyr.app.frp.manager.server.dto.proxy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 代理总览响应（GET /api/proxies/overview）。
 *
 * 只读聚合：把**所有** frpc 配置里的 proxies 按配置分组返回，
 * 让用户在一个页面里看清「哪个客户端暴露了哪些入口」，改还是回到对应配置去改。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProxyOverviewDTO {

    @Builder.Default
    private List<ProxyGroupDTO> groups = new ArrayList<>();

    /** 统计：profileCount（frpc 配置数）/ proxyCount（代理总数）/ runningCount（在跑的 frpc 数） */
    @Builder.Default
    private Map<String, Object> stats = new LinkedHashMap<>();
}
