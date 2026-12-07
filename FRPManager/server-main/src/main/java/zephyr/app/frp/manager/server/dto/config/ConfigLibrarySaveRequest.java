package zephyr.app.frp.manager.server.dto.config;

import java.util.Map;
import lombok.Data;

/**
 * 保存配置库条目的请求体（POST /api/config-library）。
 * 内容就是前端表单生成的 JSON，后端只做校验与落盘。
 *
 * @author BREEZE
 */
@Data
public class ConfigLibrarySaveRequest {

    /** frps / frpc */
    private String role;

    /** 条目名称（会用于文件名，非法字符会被替换） */
    private String name;

    /** 配置内容（JSON 对象） */
    private Map<String, Object> config;
}
