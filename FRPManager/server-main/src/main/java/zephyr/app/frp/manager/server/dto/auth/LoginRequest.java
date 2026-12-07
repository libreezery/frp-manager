package zephyr.app.frp.manager.server.dto.auth;

import lombok.Data;

/**
 * 登录请求体（POST /api/auth/login）。
 *
 * @author BREEZE
 */
@Data
public class LoginRequest {

    private String username;

    private String password;
}
