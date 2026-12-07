package zephyr.app.frp.manager.server.dto.setting;

import lombok.Data;

/**
 * 数据根目录请求体（`POST /api/settings/root/preview|apply`）。
 *
 * @author BREEZE
 */
@Data
public class StorageRootRequest {

    /** 目标根目录（绝对路径；相对路径按启动工作目录解析） */
    private String rootDir;
}
