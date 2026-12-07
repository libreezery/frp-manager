package zephyr.app.frp.manager.server.dto.auth;

import lombok.Data;

/**
 * 修改账号资料请求（PUT /api/auth/profile）。
 * 用户名用于登录，昵称用于界面展示（顶部/侧栏/问候语）。
 * 两者都留空则不修改对应对字段；昵称留空时回退为用户名。
 *
 * @author BREEZE
 */
@Data
public class ProfileUpdateRequest {

    /** 新的登录用户名（3-32 位字母/数字/下划线） */
    private String username;

    /** 展示昵称（最长 32 字，可空 → 用用户名） */
    private String displayName;
}
