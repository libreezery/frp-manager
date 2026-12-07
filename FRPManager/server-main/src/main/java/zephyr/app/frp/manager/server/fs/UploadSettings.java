package zephyr.app.frp.manager.server.fs;

/**
 * 上传相关的配置项常量：属性名与默认值只在这里定义一次。
 *
 * 注意：**目录类配置已不再放这里** —— 上传的程序、上传的配置文件、托管配置、配置库
 * 都统一由数据根目录派生，见 {@link zephyr.app.frp.manager.common.util.WorkspacePaths}。
 * 本类只保留与「上传行为」本身有关的参数。
 *
 * @author BREEZE
 */
public final class UploadSettings {

    /** 程序文件大小上限（MB） */
    public static final String KEY_MAX_SIZE_MB = "app.upload.max-size-mb";

    public static final String DEFAULT_MAX_SIZE_MB = "200";

    private UploadSettings() {
    }
}
