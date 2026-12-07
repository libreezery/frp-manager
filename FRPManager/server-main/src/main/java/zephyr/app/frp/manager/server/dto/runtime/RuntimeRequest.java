package zephyr.app.frp.manager.server.dto.runtime;

import lombok.Data;

/**
 * 启动 / 停止运行实例的请求体。
 * @author BREEZE
 */
@Data
public class RuntimeRequest {

    /** 启动时用：配置档案 id */
    private Long profileId;

    /** 停止时用：实例 id（表 frp_process 主键） */
    private Long instanceId;

    /** 停止时用：true = 直接强杀（默认先优雅停止） */
    private boolean force;
}
