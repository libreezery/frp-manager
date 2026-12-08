package zephyr.app.frp.manager.server.dto.monitor;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 监控页顶部切换下拉的一项：本机运行中的 frps 实例，或用户配置的远程端。
 *
 * 为什么要区分 kind：同一台机器可能并行跑多套 frps 配置（面板端口各不同），
 * 而 frps 也可能根本不在这台机器上（服务器 / docker）——监控数据必须指明「看的到底是谁的面板」。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FrpsInstanceDTO {

    /** 目标类型：LOCAL（本机运行实例）/ REMOTE（已配置的远程端） */
    private String kind;

    /** 本机档案 id（REMOTE 时为 null） */
    private Long profileId;

    /** 显示名：本机为档案名，远程端为远程端名称 */
    private String profileName;

    /** 远程端 id（LOCAL 时为 null） */
    private Long remoteId;

    /** 运行实例 id（frp_process.id；REMOTE 时为 0，没有本地进程） */
    private long instanceId;

    /** 本地进程号（REMOTE 时为 null） */
    private Long pid;

    /** 远程端的面板地址（REMOTE 时给出，便于用户核对填得对不对） */
    private String panelUrl;
}
