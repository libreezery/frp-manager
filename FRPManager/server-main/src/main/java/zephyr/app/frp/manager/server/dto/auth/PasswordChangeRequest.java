package zephyr.app.frp.manager.server.dto.auth;

import lombok.Data;

/**
 * 修改密码请求（PUT /api/auth/password）。
 * 必须提供当前密码；新密码与初始化时的强度规则一致（≥8 位且同时含字母与数字）。
 *
 * @author BREEZE
 */
@Data
public class PasswordChangeRequest {

    private String currentPassword;

    private String newPassword;
}
