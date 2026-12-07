package zephyr.app.frp.manager.server.dto.auth;

import lombok.Data;

/**
 * 首次初始化请求体（POST /api/auth/setup）。
 * displayName 可空，留空时用用户名作为昵称。
 *
 * @author BREEZE
 */
@Data
public class SetupRequest {

    private String username;

    private String password;

    /** 展示昵称（可空） */
    private String displayName;
}
