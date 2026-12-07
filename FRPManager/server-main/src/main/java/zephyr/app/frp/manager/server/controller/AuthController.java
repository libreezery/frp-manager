package zephyr.app.frp.manager.server.controller;

import javax.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zephyr.app.frp.manager.common.dto.AppResponse;
import zephyr.app.frp.manager.server.dto.auth.AuthStatusDTO;
import zephyr.app.frp.manager.server.dto.auth.LoginRequest;
import zephyr.app.frp.manager.server.dto.auth.LoginResultDTO;
import zephyr.app.frp.manager.server.dto.auth.PasswordChangeRequest;
import zephyr.app.frp.manager.server.dto.auth.ProfileUpdateRequest;
import zephyr.app.frp.manager.server.dto.auth.SetupRequest;
import zephyr.app.frp.manager.server.dto.auth.UserInfoDTO;
import zephyr.app.frp.manager.server.service.AuthService;

/**
 * 鉴权接口（前三个免登录，由 WebConfig 中的拦截器排除路径放行）。
 * GET  /api/auth/status  是否已初始化（免登录）
 * POST /api/auth/setup   首次初始化管理员账号（免登录，仅首次有效）
 * POST /api/auth/login   账号密码登录（免登录）
 * POST /api/auth/logout  注销当前会话（需登录）
 * GET  /api/auth/me      当前登录用户（需登录）
 * PUT  /api/auth/profile  修改用户名 / 昵称（需登录）
 * PUT  /api/auth/password 修改密码（需登录，校验当前密码）
 *
 * @author BREEZE
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String UA_HEADER = "User-Agent";

    private final AuthService authService;

    /** 是否信任反向代理传来的真实 IP（默认不信任，避免伪造 X-Forwarded-For 绕过限流） */
    private final boolean trustProxy;

    public AuthController(
            AuthService authService,
            @Value("${app.auth.trust-proxy:false}") boolean trustProxy) {
        this.authService = authService;
        this.trustProxy = trustProxy;
    }

    /**
     * 取来源 IP：默认用连接地址；部署在 Nginx 等反向代理后面时，
     * 把 app.auth.trust-proxy 设为 true 才会读 X-Forwarded-For / X-Real-IP。
     * 不默认信任的原因：这两个头客户端可以随便伪造，信任了等于让限流形同虚设。
     */
    private String clientIp(HttpServletRequest request) {
        if (trustProxy) {
            final String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.trim().isEmpty()) {
                return forwarded.split(",")[0].trim();
            }
            final String realIp = request.getHeader("X-Real-IP");
            if (realIp != null && !realIp.trim().isEmpty()) {
                return realIp.trim();
            }
        }
        return request.getRemoteAddr();
    }

    /** 初始化状态：前端路由守卫据此决定进初始化页还是登录页 */
    @GetMapping("/status")
    public AppResponse<AuthStatusDTO> status() {
        return AppResponse.success(authService.status());
    }

    /** 首次初始化：成功后直接返回 token 与用户信息 */
    @PostMapping("/setup")
    public AppResponse<LoginResultDTO> setup(@RequestBody SetupRequest request, HttpServletRequest servletRequest) {
        final LoginResultDTO result = authService.setup(request, servletRequest.getHeader(UA_HEADER));
        return AppResponse.success("账号创建成功", result);
    }

    /** 登录：返回 token 与用户信息 */
    @PostMapping("/login")
    public AppResponse<LoginResultDTO> login(@RequestBody LoginRequest request, HttpServletRequest servletRequest) {
        final LoginResultDTO result = authService.login(
                request, servletRequest.getHeader(UA_HEADER), clientIp(servletRequest));
        return AppResponse.success("登录成功", result);
    }

    /** 登出：吊销 Authorization 头里的会话 */
    @PostMapping("/logout")
    public AppResponse<Void> logout(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        authService.logout(extractToken(authorization));
        return AppResponse.success("已退出登录", null);
    }

    /** 当前用户：用于前端刷新页面后恢复登录态 */
    @GetMapping("/me")
    public AppResponse<UserInfoDTO> me() {
        return AppResponse.success(authService.currentUser());
    }

    /** 修改账号资料：登录用户名与展示昵称 */
    @PutMapping("/profile")
    public AppResponse<UserInfoDTO> updateProfile(@RequestBody ProfileUpdateRequest request) {
        return AppResponse.success("账号资料已更新", authService.updateProfile(request));
    }

    /** 修改密码：校验当前密码，成功后注销其它设备的会话 */
    @PutMapping("/password")
    public AppResponse<Void> changePassword(
            @RequestBody PasswordChangeRequest request,
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        authService.changePassword(request, extractToken(authorization));
        return AppResponse.success("密码已修改", null);
    }

    /** 从 "Bearer xxx" 中取出 token；格式不符返回 null（登出走幂等语义） */
    private String extractToken(String authorization) {
        if (authorization == null || !authorization.startsWith(BEARER_PREFIX)) {
            return null;
        }
        return authorization.substring(BEARER_PREFIX.length()).trim();
    }
}
