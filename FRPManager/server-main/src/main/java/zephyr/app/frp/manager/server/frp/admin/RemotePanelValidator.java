package zephyr.app.frp.manager.server.frp.admin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import zephyr.app.frp.manager.server.dto.monitor.RemotePanelSaveRequest;

/**
 * 远程面板字段校验（纯函数，无数据库依赖，便于单测）。
 *
 * 规则的出发点是「填错就别让它存进去，否则监控页只会给一句连不上」：
 * 1) name 必填且不长，列表里要能一眼分辨；
 * 2) host 只填地址本身——带 http:// 会被拼成 http://http://...；填 0.0.0.0 是监听地址，不是可连地址；
 * 3) port 1~65535；
 * 4) 面板账号密码要么都填、要么都不填（只填一半时 frp 面板必然鉴权失败，用户很难定位）。
 *
 * @author BREEZE
 */
public final class RemotePanelValidator {

    private static final int NAME_MAX_LENGTH = 32;
    private static final int HOST_MAX_LENGTH = 255;
    private static final int REMARK_MAX_LENGTH = 200;

    /** 监听地址，不是可连接地址 */
    private static final List<String> LISTEN_ONLY_HOSTS = Arrays.asList("0.0.0.0", "::", "::0", "*");

    /** 不应出现在地址里的字符（协议前缀、路径、空白） */
    private static final Pattern BAD_HOST_CHARS = Pattern.compile("[\\s/\\\\]");

    private RemotePanelValidator() {
    }

    /** 返回错误列表，空表示通过 */
    public static List<String> validate(RemotePanelSaveRequest request) {
        final List<String> errors = new ArrayList<>();
        if (request == null) {
            errors.add("请求内容不能为空");
            return errors;
        }
        final String name = trim(request.getName());
        if (name.isEmpty()) {
            errors.add("请填写远程端名称（如「阿里云 HK」）");
        } else if (name.length() > NAME_MAX_LENGTH) {
            errors.add("远程端名称不能超过 " + NAME_MAX_LENGTH + " 个字符");
        }

        final String host = trim(request.getHost());
        if (host.isEmpty()) {
            errors.add("请填写面板地址（服务器 IP 或域名）");
        } else if (host.length() > HOST_MAX_LENGTH) {
            errors.add("面板地址过长");
        } else if (LISTEN_ONLY_HOSTS.contains(host)) {
            errors.add("面板地址不能填 " + host + "（那是监听地址），请填服务器实际 IP 或域名");
        } else if (BAD_HOST_CHARS.matcher(host).find()) {
            errors.add("面板地址只填 IP 或域名，不要带 http:// 或路径");
        }

        if (request.getPort() < 1 || request.getPort() > 65535) {
            errors.add("面板端口需在 1~65535 之间");
        }

        final boolean hasUser = !trim(request.getUsername()).isEmpty();
        final boolean hasPassword = !trim(request.getPassword()).isEmpty();
        // 编辑时密码留空表示沿用旧密码，此时只按用户名判断即可
        if (hasUser && !hasPassword && request.getId() == null) {
            errors.add("填了面板用户名就要填密码（frp 面板需要基本认证）");
        }

        if (trim(request.getRemark()).length() > REMARK_MAX_LENGTH) {
            errors.add("备注不能超过 " + REMARK_MAX_LENGTH + " 个字符");
        }
        return errors;
    }

    /** null 安全 trim */
    static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
