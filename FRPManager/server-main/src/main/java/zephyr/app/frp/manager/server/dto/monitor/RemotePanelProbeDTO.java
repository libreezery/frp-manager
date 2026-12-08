package zephyr.app.frp.manager.server.dto.monitor;

import java.util.LinkedHashMap;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 「测试连接」结果：只回答能不能连上、面板版本是什么，不含凭据。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RemotePanelProbeDTO {

    /** 是否连通（能读到 /api/serverinfo） */
    private boolean ok;

    /** 失败原因 / 成功提示 */
    private String message;

    /** 面板地址（不含凭据） */
    private String panelUrl;

    /** 面板返回的 serverinfo（失败时为空） */
    @Builder.Default
    private Map<String, Object> server = new LinkedHashMap<>();
}
