package zephyr.app.frp.manager.server.dto.profile;

import java.util.Map;
import lombok.Data;

/**
 * 新增/编辑档案的请求体（只含配置文件信息，程序路径在系统设置里配置）。
 *
 * 两种配置来源：
 * - configMode = EXTERNAL：填 configPath（本地已有配置文件，后端只读）；
 * - configMode = MANAGED ：填 config（JSON 对象）；
 *   默认写到管理台自己的托管目录，若 writeBack=true 则按 configPath 的原格式**写回该文件**（覆盖前自动备份）。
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

    /** 配置文件路径（EXTERNAL 必填；MANAGED 且 writeBack=true 时必填，即写回目标） */
    private String configPath;

    /** EXTERNAL / MANAGED，缺省按 EXTERNAL 处理 */
    private String configMode;

    /** MANAGED 模式下的配置内容（JSON 对象） */
    private Map<String, Object> config;

    /**
     * MANAGED 模式下是否把内容写回 configPath 指向的用户文件。
     * 用户可能用 docker 等方式自己启动 frp，只有写回原文件，表单里的修改才真正生效。
     */
    private boolean writeBack;

    private String remark;

    /** 是否「自启」（管理台启动时自动拉起 + 后台心跳守护）；null 表示编辑时不改原值，新增时按 false */
    private Boolean autoStart;
}
