package zephyr.app.frp.manager.server.dto.monitor;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 一个正在运行的 frps 实例（监控页顶部的切换下拉用）。
 *
 * 同一台机器可能并行跑多套 frps 配置，各自面板端口不同；监控数据必须指明属于哪个实例，
 * 否则用户看到的是「不知道谁的数字」。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FrpsInstanceDTO {

    private long profileId;

    private String profileName;

    /** 运行实例 id（frp_process.id） */
    private long instanceId;

    private Long pid;
}
