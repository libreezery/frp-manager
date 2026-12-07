package zephyr.app.frp.manager.server.dto.monitor;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 单个代理的日流量趋势（来自 GET /api/traffic/{name}）。
 *
 * 面板只返回两组数字（按天，末尾为今天），没有日期；标签由服务端按「今天往前推」补齐，
 * 前端拿去直接画折线/柱状图，不用再猜。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TrafficTrendDTO {

    private String name;

    /** 日期标签，如 12-01，与下面两个数组一一对应 */
    @Builder.Default
    private List<String> labels = new ArrayList<>();

    @Builder.Default
    private List<Long> trafficIn = new ArrayList<>();

    @Builder.Default
    private List<Long> trafficOut = new ArrayList<>();

    private long totalIn;

    private long totalOut;
}
