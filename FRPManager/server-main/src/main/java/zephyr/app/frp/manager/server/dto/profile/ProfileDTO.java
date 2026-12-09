package zephyr.app.frp.manager.server.dto.profile;

import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 配置档案的对外视图（只描述配置文件，程序路径在系统设置里）。
 * 1) configMode：EXTERNAL（本地文件）/ MANAGED（表单配置，后端落 JSON）；
 * 2) EXTERNAL 下 config 为空；MANAGED 下 config 为可编辑的 JSON 结构；
 * 3) writeBack：MANAGED 时内容写回用户自己那份文件（而不是托管目录）；
 * 4) configExists / running 是实时状态，避免用户看到失效配置却不知道。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProfileDTO {

    private Long id;

    private String role;

    private String name;

    /** 实际生效的配置文件路径（MANAGED 且 writeBack=false 时为后端生成的托管 JSON） */
    private String configPath;

    /** EXTERNAL / MANAGED */
    private String configMode;

    /** MANAGED 模式下的配置内容（EXTERNAL 为 null） */
    private Map<String, Object> config;

    /** MANAGED 模式下是否写回用户自己的配置文件（true 时 configPath 就是用户那份文件） */
    private boolean writeBack;

    private String remark;

    /** 是否「自启」：管理台启动时自动拉起 + 后台心跳守护 */
    private boolean autoStart;

    /** 配置文件当前是否存在 */
    private boolean configExists;

    /** 这套档案是否有进程在运行（按运行实例判断，多进程场景不会误报） */
    private boolean running;

    /** 运行中的实例 id（running=true 时有值，用于停止/看日志） */
    private long instanceId;

    private Long pid;

    /**
     * 配置摘要（来自 ProfileInspector）：frps 有 bindPort/dashboardPort/vhostHTTPPort，
     * frpc 有 serverAddr/serverPort/proxies；两种角色都有 tokenConfigured。
     * 卡片上展示这些信息，比展示文件路径有用得多。
     */
    private Map<String, Object> summary;

    private List<String> warnings;

    private String createdAt;

    private String updatedAt;
}
