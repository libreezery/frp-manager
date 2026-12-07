package zephyr.app.frp.manager.server.dto.profile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.Data;

/**
 * 配置文件校验结果：用户填完/选完配置文件后即时反馈「能不能用、读到了什么」。
 * 程序路径在系统设置里统一配置，因此这里只涉及配置文件。
 *
 * warnings 是「能保存但不建议」的提示（如缺少 token、非 TOML 格式），不阻断保存。
 *
 * @author BREEZE
 */
@Data
public class ProfileValidateResult {

    private String role;

    private String configPath;

    private boolean configExists;

    /** 从配置文件解析出的关键字段（与概览 detail 同结构） */
    private Map<String, Object> summary = new LinkedHashMap<>();

    /** 非阻断性提示 */
    private List<String> warnings = new ArrayList<>();
}
