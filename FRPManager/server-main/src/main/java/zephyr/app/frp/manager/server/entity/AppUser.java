package zephyr.app.frp.manager.server.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 管理员账号（对应表 app_user）。
 * 保留 @NoArgsConstructor / @AllArgsConstructor：RowMapper 与 Builder 混用时不加会踩反射实例化的坑。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AppUser {

    private Long id;

    private String username;

    /** PBKDF2 哈希串，格式见 PasswordHasher */
    private String passwordHash;

    private String displayName;

    /** 创建时间（epoch 毫秒） */
    private Long createdAt;

    /** 最近登录时间（epoch 毫秒，可空） */
    private Long lastLoginAt;
}
