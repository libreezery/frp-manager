package zephyr.app.frp.manager.server.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 登录会话（对应表 user_session）。
 * 采用不透明随机 token + 服务端存储，便于随时吊销（登出/改密），不用 JWT。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserSession {

    private String token;

    private Long userId;

    /** 创建时间（epoch 毫秒） */
    private Long createdAt;

    /** 过期时间（epoch 毫秒） */
    private Long expiresAt;

    private String userAgent;
}
