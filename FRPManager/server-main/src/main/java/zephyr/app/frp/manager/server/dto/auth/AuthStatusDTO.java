package zephyr.app.frp.manager.server.dto.auth;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 初始化状态：前端据此决定进「初始化账号页」还是「登录页」。
 * username 仅在已初始化时有值，用于登录页提示，不含任何敏感信息。
 *
 * @author BREEZE
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AuthStatusDTO {

    private boolean initialized;

    private String username;
}
