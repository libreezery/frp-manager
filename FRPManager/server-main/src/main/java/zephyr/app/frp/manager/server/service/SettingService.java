package zephyr.app.frp.manager.server.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import zephyr.app.frp.manager.common.exception.BizException;
import zephyr.app.frp.manager.common.util.PlatformSupport;
import zephyr.app.frp.manager.common.util.TimeUtils;
import zephyr.app.frp.manager.common.util.WorkspacePaths;
import zephyr.app.frp.manager.server.dto.setting.SettingsDTO;
import zephyr.app.frp.manager.server.dto.setting.SettingsUpdateRequest;
import zephyr.app.frp.manager.server.frp.ProfileInspector;
import zephyr.app.frp.manager.server.fs.UploadSettings;
import zephyr.app.frp.manager.server.repository.SettingRepository;

/**
 * 系统设置：frps / frpc 可执行程序路径 + 数据根目录（全局唯一，与「配置档案」解耦）。
 *
 * 约定：
 * 1) 路径允许先空着保存，但前端会提示「未配置」并引导去设置；
 * 2) 路径存在性实时检查，文件被移走也能看出来；
 * 3) 只登记路径，不启动进程（启停属于后续版本）；
 * 4) 数据根目录本身由 {@link WorkspacePaths} 解析（启动时确定），本类只负责
 *    「是否已确认过根目录」这类与它配套的数据库开关（root.confirmed）。
 *
 * @author BREEZE
 */
@Service
public class SettingService {

    private static final Logger log = LoggerFactory.getLogger(SettingService.class);

    /** 设置键：frps 可执行程序（键名沿用历史命名，值可能是 Linux 下无 .exe 的路径） */
    public static final String KEY_FRPS_EXE = "frps.exe.path";

    /** 设置键：frpc 可执行程序（同上） */
    public static final String KEY_FRPC_EXE = "frpc.exe.path";

    /** 设置键：用户已确认过数据根目录（选了默认位置也算，避免每次进入都弹引导） */
    public static final String KEY_ROOT_CONFIRMED = "root.confirmed";

    private final SettingRepository settingRepository;
    private final WorkspacePaths workspacePaths;
    private final long exeUploadMaxMb;

    public SettingService(
            SettingRepository settingRepository,
            WorkspacePaths workspacePaths,
            @Value("${" + UploadSettings.KEY_MAX_SIZE_MB + ":" + UploadSettings.DEFAULT_MAX_SIZE_MB + "}")
            long exeUploadMaxMb) {
        this.settingRepository = settingRepository;
        this.workspacePaths = workspacePaths;
        this.exeUploadMaxMb = exeUploadMaxMb;
    }

    /** 读取设置（含文件存在性、数据根目录与只读目录信息） */
    public SettingsDTO get() {
        final Map<String, String> values = settingRepository.findAll();
        final String frps = safeGet(values, KEY_FRPS_EXE);
        final String frpc = safeGet(values, KEY_FRPC_EXE);
        final boolean frpsExists = isFile(frps);
        final boolean frpcExists = isFile(frpc);
        final Path pendingRoot = workspacePaths.pendingRoot();
        return SettingsDTO.builder()
                .frpsExePath(frps)
                .frpcExePath(frpc)
                .frpsExeExists(frpsExists)
                .frpcExeExists(frpcExists)
                // 只要有一个角色能用就不算「未配置」：只用 frpc 的用户不该被反复提醒去配 frps
                .executableReady(frpsExists || frpcExists)
                .rootDir(workspacePaths.root().toString())
                .rootSource(workspacePaths.source().name())
                .rootSourceLabel(workspacePaths.source().getLabel())
                .rootSwitchable(workspacePaths.rootSwitchable())
                .rootConfigured(isRootConfigured(values))
                .pendingRootDir(pendingRoot == null ? "" : pendingRoot.toString())
                .bootstrapFile(workspacePaths.bootstrapFile().toString())
                .workingDir(workspacePaths.workingDir().toString())
                .dbFile(workspacePaths.dbFile().toString())
                .configDir(workspacePaths.configDir().toString())
                .libraryDir(workspacePaths.libraryDir().toString())
                .binDir(workspacePaths.binDir().toString())
                .configUploadDir(workspacePaths.configUploadDir().toString())
                .exeUploadMaxMb(exeUploadMaxMb)
                .osLabel(PlatformSupport.osLabel())
                .osKey(PlatformSupport.osKey())
                .arch(PlatformSupport.archLabel())
                .osArchKey(PlatformSupport.osArchKey())
                .exeSuffix(PlatformSupport.exeSuffix())
                .build();
    }

    /**
     * 只更新某个角色的程序路径（上传成功后自动登记用）。
     * 与 save() 分开：上传接口只关心一个角色，不应该顺手覆盖另一个角色的路径。
     *
     * @param role frps / frpc
     * @param exePath 落盘后的绝对路径
     */
    @Transactional
    public void updateExePath(String role, String exePath) {
        final String key = ProfileInspector.ROLE_FRPS.equals(role) ? KEY_FRPS_EXE : KEY_FRPC_EXE;
        settingRepository.upsert(key, normalizeExePath(exePath, role), TimeUtils.nowMillis());
        log.info("{} 程序路径已更新为: {}", role, exePath);
    }

    /**
     * 保存设置：路径规范化（相对路径转绝对路径），非空即保存，不存在只记日志不阻断。
     * 不阻断的原因：用户可能先把路径登记下来，稍后再拷贝程序文件。
     */
    @Transactional
    public SettingsDTO save(SettingsUpdateRequest request) {
        if (request == null) {
            throw BizException.badRequest("请求内容不能为空");
        }
        final long now = TimeUtils.nowMillis();
        settingRepository.upsert(KEY_FRPS_EXE, normalizeExePath(request.getFrpsExePath(), "frps"), now);
        settingRepository.upsert(KEY_FRPC_EXE, normalizeExePath(request.getFrpcExePath(), "frpc"), now);
        final SettingsDTO result = get();
        log.info("程序路径已更新: frps={}, frpc={}", result.getFrpsExePath(), result.getFrpcExePath());
        return result;
    }

    /**
     * 标记「根目录已确认」（用户在首次引导里选择「就用默认位置」时调用）。
     * 只写数据库开关，不动文件，因此不需要重启。
     */
    @Transactional
    public SettingsDTO confirmRoot() {
        settingRepository.upsert(KEY_ROOT_CONFIRMED, "1", TimeUtils.nowMillis());
        log.info("数据根目录已确认: {}", workspacePaths.root());
        return get();
    }

    /** 取某个角色的程序路径（frps / frpc），未配置返回空字符串 */
    public String exePath(String role) {
        final String key = ProfileInspector.ROLE_FRPS.equals(role) ? KEY_FRPS_EXE : KEY_FRPC_EXE;
        return settingRepository.findValue(key);
    }

    /**
     * 根目录是否「已确认过」：显式属性 / 引导文件 / 数据库开关任一命中即为 true。
     * 三者都没有 = 真正意义上的第一次进入，前端才弹引导。
     */
    private boolean isRootConfigured(Map<String, String> values) {
        if (workspacePaths.source() != WorkspacePaths.Source.DEFAULT) {
            return true;
        }
        if (workspacePaths.hasBootstrap()) {
            return true;
        }
        return "1".equals(safeGet(values, KEY_ROOT_CONFIRMED));
    }

    /** 路径规范化：空白按「未配置」处理；相对路径按工作目录转绝对路径 */
    private String normalizeExePath(String raw, String role) {
        if (raw == null || raw.trim().isEmpty()) {
            return "";
        }
        final Path path = Paths.get(raw.trim()).toAbsolutePath().normalize();
        if (!Files.isRegularFile(path)) {
            log.warn("{} 程序路径指向的文件不存在: {}", role, path);
        }
        return path.toString();
    }

    /** Map 取值并去空白 */
    private String safeGet(Map<String, String> values, String key) {
        final String value = values.get(key);
        return value == null ? "" : value.trim();
    }

    /** 文件是否存在 */
    private boolean isFile(String path) {
        return !path.isEmpty() && Files.isRegularFile(Paths.get(path));
    }
}
