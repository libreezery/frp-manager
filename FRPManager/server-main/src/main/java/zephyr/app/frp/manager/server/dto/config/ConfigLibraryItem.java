package zephyr.app.frp.manager.server.dto.config;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 配置库条目：`data/configs/library` 下的一个 JSON 配置文件。
 * 文件名即条目名（如 `frpc-测试客户端.json`），内容就是可直接使用的配置 JSON。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConfigLibraryItem {

    /** 文件名（含 .json），后续读取/删除都用它 */
    private String fileName;

    /** 展示名：去掉扩展名的文件名 */
    private String name;

    /** 文件内容推断出的角色：frps / frpc */
    private String role;

    /** 文件大小（字节） */
    private long size;

    /** 最后修改时间（yyyy-MM-dd HH:mm） */
    private String updatedAt;
}
