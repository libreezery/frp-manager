package zephyr.app.frp.manager.server.dto.auth;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 当前用户信息（GET /api/auth/me，以及登录结果内嵌）。
 * 只暴露展示所需字段，绝不包含 password_hash。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserInfoDTO {

    private Long id;

    private String username;

    private String displayName;

    /** 创建时间，已格式化为 yyyy-MM-dd HH:mm */
    private String createdAt;

    /** 最近登录时间，可能为 null */
    private String lastLoginAt;
}
