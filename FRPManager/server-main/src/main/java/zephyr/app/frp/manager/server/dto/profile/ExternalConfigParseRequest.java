package zephyr.app.frp.manager.server.dto.profile;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 「用表单编辑本地配置」的解析请求：给出角色与配置文件路径，后端读盘并解析成 JSON 结构。
 *
 * 为什么按路径而不是按档案 id：新建档案时还没保存、也就没有 id，
 * 但用户此时已经选好了配置文件，同样应该能直接接管到表单。
 *
 * @author BREEZE
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ExternalConfigParseRequest {

    /** frps / frpc */
    private String role;

    /** 本地配置文件路径 */
    private String configPath;
}
