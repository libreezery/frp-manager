package zephyr.app.frp.manager.server.dto.setting;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 系统设置的对外视图：
 * 1) 两个可执行程序路径 + 文件是否真的存在；
 * 2) 是否已配置完整（前端据此弹「去配置」提醒）；
 * 3) 数据根目录：当前生效位置、来源（属性/引导文件/默认）、是否允许在界面切换、
 *    已切换但未重启的「待生效目录」，以及由它派生的各子目录——这是「首次进入选目录」的数据源；
 * 4) 若干只读信息（数据库位置、托管目录、配置库目录），方便排障；
 * 5) 运行平台的描述（系统/架构/可执行文件后缀）与上传目录，
 *    前端据此显示「当前系统」提示并决定文案（Win 的 .exe / Linux 无后缀）。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SettingsDTO {

    private String frpsExePath;

    private String frpcExePath;

    private boolean frpsExeExists;

    private boolean frpcExeExists;

    /** frps 或 frpc 任一程序路径已填写且文件存在（只用一个角色也够，前端据此不再弹「去配置」提醒） */
    private boolean executableReady;

    /** 只读信息：SQLite 数据库文件 */
    private String dbFile;

    /** 数据根目录（当前生效） */
    private String rootDir;

    /** 根目录来源标识：PROPERTY / BOOTSTRAP / DEFAULT */
    private String rootSource;

    /** 根目录来源中文描述 */
    private String rootSourceLabel;

    /** 是否允许在界面切换根目录（由 app.root.dir 显式固定时为 false） */
    private boolean rootSwitchable;

    /** 用户是否已确认过根目录（false = 第一次进入，前端弹引导） */
    private boolean rootConfigured;

    /** 已写入引导文件但尚未重启生效的根目录；为空表示无待生效变化 */
    private String pendingRootDir;

    /** 引导文件路径（frp-manager.root） */
    private String bootstrapFile;

    /** 启动工作目录（引导文件所在处） */
    private String workingDir;

    /** 只读信息：表单生成渲染出的 TOML 目录 */
    private String configDir;

    /** 只读信息：配置库（JSON）目录 */
    private String libraryDir;

    /** 只读信息：上传的程序目录（data/bin） */
    private String binDir;

    /** 只读信息：上传的配置文件目录（data/configs/uploaded） */
    private String configUploadDir;

    /** 程序上传大小上限（MB） */
    private long exeUploadMaxMb;

    /** 当前系统展示名，如 Windows / Linux / macOS */
    private String osLabel;

    /** 系统标识，如 windows / linux / darwin */
    private String osKey;

    /** 当前架构，如 amd64 / arm64 */
    private String arch;

    /** frp 发行包目标标识，如 linux_amd64（用于提示该下载哪个版本） */
    private String osArchKey;

    /** 可执行文件后缀：Windows 为 .exe，其它平台为空串 */
    private String exeSuffix;
}
