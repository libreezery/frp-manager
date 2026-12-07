package zephyr.app.frp.manager.server.dto.setting;

import lombok.Data;

/**
 * 系统设置（可写部分）：目前只有两个可执行程序路径。
 * 程序路径是**全局唯一**的：一套管理台固定用一份 frps.exe / frpc.exe，
 * 多套「配置」的切换只影响配置文件，不换程序。
 *
 * @author BREEZE
 */
@Data
public class SettingsUpdateRequest {

    /** frps 可执行文件路径（可空 = 未配置） */
    private String frpsExePath;

    /** frpc 可执行文件路径（可空 = 未配置） */
    private String frpcExePath;
}
