package zephyr.app.frp.manager.server.dto.fs;

import lombok.Data;

/**
 * 文件选择请求体（POST /api/fs/pick）。
 *
 * @author BREEZE
 */
@Data
public class FilePickRequest {

    /** exe / config / any 选文件，dir 选目录（决定对话框类型与过滤） */
    private String kind;

    /** 初始目录，可空 */
    private String initialDir;
}
