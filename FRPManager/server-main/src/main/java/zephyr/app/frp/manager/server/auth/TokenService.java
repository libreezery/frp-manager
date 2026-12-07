package zephyr.app.frp.manager.server.auth;

import java.security.SecureRandom;
import java.util.Base64;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 会话 token 生成：32 字节强随机 → Base64URL（无填充），
 * 不携带任何用户信息，服务端存表校验，登出即可吊销。
 *
 * @author BREEZE
 */
@Component
public class TokenService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int TOKEN_BYTES = 32;
    private static final long MILLIS_PER_HOUR = 3_600_000L;

    private final long sessionHours;

    public TokenService(@Value("${app.auth.session-hours:168}") long sessionHours) {
        this.sessionHours = sessionHours;
    }

    /** 生成新 token */
    public String newToken() {
        final byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 由当前时间推算过期时间（epoch 毫秒） */
    public long expiryAt(long nowMillis) {
        return nowMillis + sessionHours * MILLIS_PER_HOUR;
    }

    /** 会话有效期（小时），用于前端提示 */
    public long getSessionHours() {
        return sessionHours;
    }
}
