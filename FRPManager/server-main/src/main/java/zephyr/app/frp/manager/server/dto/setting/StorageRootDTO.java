package zephyr.app.frp.manager.server.dto.setting;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 数据根目录切换的预览 / 执行结果（`/api/settings/root/preview`、`/api/settings/root/apply`）。
 *
 * 设计要点：
 * 1) preview 与 apply 返回同一结构：前端先用 preview 让用户看清「会搬哪些东西」，
 *    再点确认执行，避免一选目录就动了文件；
 * 2) items 是给人看的迁移清单（大小/数量），warnings 是可继续但需要知道的问题；
 * 3) restartRequired 为 true 时前端必须明确提示「重启服务后生效」——
 *    数据库连接在启动时已绑定，运行中换不了路径。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StorageRootDTO {

    /** 目标根目录（绝对路径，已规范化） */
    private String rootDir;

    /** 当前生效的根目录 */
    private String currentRoot;

    /** 目标与当前是否同一个目录 */
    private boolean sameAsCurrent;

    /** 目标目录是否已存在 */
    private boolean exists;

    /** 目标目录（或其最近的已存在父目录）是否可写 */
    private boolean writable;

    /** 是否允许在界面切换（被 app.root.dir 显式固定时不能） */
    private boolean switchable;

    /** 目标目录里是否已经有数据库文件（有则拒绝，避免覆盖他人数据） */
    private boolean hasDatabase;

    /** 迁移清单（人话描述，如「数据库 frp-manager.db（1.2 MB）」） */
    @Builder.Default
    private List<String> items = new ArrayList<>();

    /** 非阻断提示（如同名文件已跳过） */
    @Builder.Default
    private List<String> warnings = new ArrayList<>();

    /** 是否已实际执行切换 */
    private boolean applied;

    /** 是否需要重启服务后生效 */
    private boolean restartRequired;

    /** 一句话结论，前端直接展示 */
    private String message;
}
