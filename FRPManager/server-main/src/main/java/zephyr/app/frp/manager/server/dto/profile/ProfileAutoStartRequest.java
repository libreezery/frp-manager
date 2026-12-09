package zephyr.app.frp.manager.server.dto.profile;

import lombok.Data;

/**
 * 「自启」开关请求体（档案卡片上直接切换，不用打开编辑弹窗）。
 *
 * @author BREEZE
 */
@Data
public class ProfileAutoStartRequest {

    /** 是否开启自启；缺省按 false（关闭）处理 */
    private Boolean enabled;
}
