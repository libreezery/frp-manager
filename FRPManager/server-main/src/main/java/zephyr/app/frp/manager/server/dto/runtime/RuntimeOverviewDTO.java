package zephyr.app.frp.manager.server.dto.runtime;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 运行总览（GET /api/runtime/list）：当前运行中 + 最近结束的实例。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RuntimeOverviewDTO {

    /** 运行中的实例（多进程多配置） */
    @Builder.Default
    private List<ProcessDTO> running = new ArrayList<>();

    /** 最近结束的实例（排查「刚才为什么退出」用） */
    @Builder.Default
    private List<ProcessDTO> recent = new ArrayList<>();

    /** 概览页「配置运行」网格的数据源：每套档案一张卡 */
    @Builder.Default
    private List<RunCardDTO> cards = new ArrayList<>();

    /** 统计：runningCount / frpsCount / frpcCount */
    @Builder.Default
    private java.util.Map<String, Object> stats = new java.util.LinkedHashMap<>();
}
