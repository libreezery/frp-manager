package zephyr.app.frp.manager.server.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * FRP 配置档案（对应表 frp_profile）。
 * 一条记录 = 一个角色的「一份配置」；可执行程序路径已移到系统设置（全局唯一），
 * 因此档案只描述配置文件，不再持有 exe 路径。
 *
 * 配置有两种来源（configMode）：
 * - EXTERNAL：用户指定的本地配置文件（任意 TOML/YAML/JSON），后端只读不改；
 * - MANAGED：由「表单生成」产生，内容以 JSON 存库（config_json）：
 *   writeBack=false 时后端渲染成 JSON 写进管理台自己的托管目录；
 *   writeBack=true 时按原文件格式（toml/json）**写回用户的配置文件**，让非管理台启动的 frp 也生效。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FrpProfile {

    /** 配置来源：使用用户指定的本地文件 */
    public static final String MODE_EXTERNAL = "EXTERNAL";

    /** 配置来源：表单生成（JSON 存库，后端渲染 TOML） */
    public static final String MODE_MANAGED = "MANAGED";

    private Long id;

    /** frps / frpc */
    private String role;

    /** 档案名称，同角色内唯一，便于用户识别（如「生产服务端」「测试客户端」） */
    private String name;

    /**
     * 实际生效的配置文件绝对路径：
     * EXTERNAL 为用户指定路径；MANAGED 为后端生成的托管 TOML 路径。
     */
    private String configPath;

    /** EXTERNAL / MANAGED */
    private String configMode;

    /** MANAGED 模式下的配置内容（JSON 字符串） */
    private String configJson;

    /**
     * MANAGED 模式下是否写回 configPath 指向的用户文件（true）还是写管理台托管目录（false）。
     * 用户可能用 docker / systemd 等方式启动 frp，只有覆盖原文件表单里的修改才会生效。
     */
    private boolean writeBack;

    private String remark;

    /**
     * 是否「自启」：管理台启动时自动拉起，并由后台心跳定时检查它是否还在运行。
     * 只对勾选过的档案生效；用户手动停止后本次管理台运行期间不再拉起（见 ManualStopRegistry）。
     */
    private boolean autoStart;

    /** 是否为当前启用档案（1/0，SQLite 无 boolean） */
    private boolean active;

    private Long createdAt;

    private Long updatedAt;
}
