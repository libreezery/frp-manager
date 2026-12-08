package zephyr.app.frp.manager.server.dto.monitor;

import lombok.Data;

/**
 * 新增 / 编辑远程 frps 面板的请求体。
 *
 * 密码语义：编辑时**留空表示沿用原密码**（前端不回显明文），要清空请显式把用户名一起清空。
 * id 只在「测试连接」时有用：密码留空时用它取已保存的密码来试连。
 *
 * @author BREEZE
 */
@Data
public class RemotePanelSaveRequest {

    /** 仅测试连接时使用：已保存的远程端 id（密码留空时回退到库里的密码） */
    private Long id;

    private String name;

    /** 服务器地址（IP 或域名），不要带协议前缀 */
    private String host;

    private int port;

    /** 面板是否走 https */
    private boolean tls;

    private String username;

    /** 留空 = 不修改（编辑场景） */
    private String password;

    private String remark;
}
