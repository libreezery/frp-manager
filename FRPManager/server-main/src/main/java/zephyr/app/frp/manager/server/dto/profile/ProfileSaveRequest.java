package zephyr.app.frp.manager.server.dto.profile;

import java.util.Map;
import lombok.Data;

/**
 * 新增/编辑档案的请求体（只含配置文件信息，程序路径在系统设置里配置）。
 *
 * 两种配置来源：
 * - configMode = EXTERNAL：填 configPath（本地已有配置文件，后端只读）；
 * - configMode = MANAGED ：填 config（JSON 对象），configPath 由后端生成托管路径。
 *
 * role 只在新增时生效；编辑时忽略，避免档案跑到另一个角色导致启用标记错位。
 *
 * @author BREEZE
 */
@Data
public class ProfileSaveRequest {

    /** frps / frpc */
    private String role;

    /** 档案名称，同角色内唯一 */
    private String name;

    /** 配置文件路径（EXTERNAL 必填；MANAGED 忽略） */
    private String configPath;

    /** EXTERNAL / MANAGED，缺省按 EXTERNAL 处理 */
    private String configMode;

    /** MANAGED 模式下的配置内容（JSON 对象） */
    private Map<String, Object> config;

    private String remark;
}
