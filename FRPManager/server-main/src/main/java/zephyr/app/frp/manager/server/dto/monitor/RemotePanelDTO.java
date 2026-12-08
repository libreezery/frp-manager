package zephyr.app.frp.manager.server.dto.monitor;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 远程 frps 面板的对外视图。
 * 约定：**不回传面板密码**，只给 hasPassword 标记；panelUrl 不含凭据，可直接展示。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RemotePanelDTO {

    private Long id;

    private String name;

    private String host;

    private int port;

    private boolean tls;

    private String username;

    /** 是否已保存过密码（前端据此提示「留空表示不修改」） */
    private boolean hasPassword;

    private String remark;

    /** 展示用面板地址，如 http://1.2.3.4:7500 */
    private String panelUrl;
}
