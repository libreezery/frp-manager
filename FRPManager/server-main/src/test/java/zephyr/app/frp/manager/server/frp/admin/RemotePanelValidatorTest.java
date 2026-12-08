package zephyr.app.frp.manager.server.frp.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import zephyr.app.frp.manager.server.dto.monitor.RemotePanelSaveRequest;

/**
 * RemotePanelValidator 单元测试：远程端填错时要在保存前拦住，别让监控页只剩「连不上」。
 * 由用户执行 mvn test 运行。
 *
 * @author BREEZE
 */
class RemotePanelValidatorTest {

    @Test
    @DisplayName("正常远程端（带账号密码）通过校验")
    void acceptValidPanel() {
        final RemotePanelSaveRequest request = request("阿里云 HK", "1.2.3.4", 7500);
        request.setUsername("admin");
        request.setPassword("secret");
        assertEquals(List.of(), RemotePanelValidator.validate(request));
    }

    @Test
    @DisplayName("匿名面板（不填账号）也允许")
    void allowAnonymousPanel() {
        assertEquals(List.of(), RemotePanelValidator.validate(request("内网", "frp.example.com", 7500)));
    }

    @Test
    @DisplayName("监听地址 / 带协议前缀 / 非法端口都要报错")
    void rejectBadHostAndPort() {
        assertTrue(hasError(request("x", "0.0.0.0", 7500), "监听地址"));
        assertTrue(hasError(request("x", "http://1.2.3.4", 7500), "不要带 http://"));
        assertTrue(hasError(request("x", "http://1.2.3.4:7500", 7500), "不要带 http://"));
        assertTrue(hasError(request("x", "1.2.3.4", 0), "1~65535"));
        assertTrue(hasError(request("x", "1.2.3.4", 70000), "1~65535"));
        assertTrue(hasError(request("", "1.2.3.4", 7500), "名称"));
    }

    @Test
    @DisplayName("只填用户名不填密码：新建时报错，编辑时视为沿用旧密码放行")
    void usernameWithoutPassword() {
        final RemotePanelSaveRequest created = request("x", "1.2.3.4", 7500);
        created.setUsername("admin");
        assertTrue(hasError(created, "密码"));

        final RemotePanelSaveRequest edited = request("x", "1.2.3.4", 7500);
        edited.setId(3L);
        edited.setUsername("admin");
        assertEquals(List.of(), RemotePanelValidator.validate(edited));
    }

    /** 造一个基础请求 */
    private RemotePanelSaveRequest request(String name, String host, int port) {
        final RemotePanelSaveRequest request = new RemotePanelSaveRequest();
        request.setName(name);
        request.setHost(host);
        request.setPort(port);
        return request;
    }

    /** 错误列表里是否包含某段文字 */
    private boolean hasError(RemotePanelSaveRequest request, String keyword) {
        return RemotePanelValidator.validate(request).stream().anyMatch(message -> message.contains(keyword));
    }
}
