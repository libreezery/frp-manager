package zephyr.app.frp.manager.server.dto.upload;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 上传结果（程序文件 / 配置文件共用）。
 *
 * 设计要点：
 * 1) 返回落盘后的**绝对路径**，前端可以直接回填到「程序路径」「配置文件路径」；
 * 2) 带上识别结果（formatLabel）与平台匹配状态，前端据此决定显示成功还是「能用但有风险」；
 * 3) warning 为空表示没有任何需要注意的地方。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UploadResultDTO {

    /** exe（可执行程序）/ config（配置文件） */
    private String kind;

    /** frps / frpc */
    private String role;

    /** 落盘后的绝对路径 */
    private String path;

    /** 落盘后的文件名 */
    private String fileName;

    /** 文件字节数 */
    private long sizeBytes;

    /** 便于展示的大小文本，如 12.4 MB */
    private String sizeText;

    /** 识别结果描述，如「Linux 可执行文件 · amd64」「TOML 配置」 */
    private String formatLabel;

    /** 与当前服务器平台是否匹配：true 匹配、false 不匹配、null 无法判断 */
    private Boolean platformMatch;

    /** 需要提醒用户的一句话，无则为空串 */
    private String warning;
}
