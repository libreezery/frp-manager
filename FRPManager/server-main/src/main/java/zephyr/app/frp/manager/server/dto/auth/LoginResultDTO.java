package zephyr.app.frp.manager.server.dto.auth;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 登录/初始化成功后的返回体：token 由前端存本地，后续请求放 Authorization 头。
 *
 * @author BREEZE
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LoginResultDTO {

    private String token;

    private UserInfoDTO user;
}
