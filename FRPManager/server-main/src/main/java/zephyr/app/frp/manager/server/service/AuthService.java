package zephyr.app.frp.manager.server.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import zephyr.app.frp.manager.common.exception.BizException;
import zephyr.app.frp.manager.common.util.PasswordHasher;
import zephyr.app.frp.manager.common.util.TimeUtils;
import zephyr.app.frp.manager.server.auth.CurrentUser;
import zephyr.app.frp.manager.server.auth.LoginThrottle;
import zephyr.app.frp.manager.server.auth.TokenService;
import zephyr.app.frp.manager.server.dto.auth.AuthStatusDTO;
import zephyr.app.frp.manager.server.dto.auth.LoginRequest;
import zephyr.app.frp.manager.server.dto.auth.LoginResultDTO;
import zephyr.app.frp.manager.server.dto.auth.PasswordChangeRequest;
import zephyr.app.frp.manager.server.dto.auth.ProfileUpdateRequest;
import zephyr.app.frp.manager.server.dto.auth.SetupRequest;
import zephyr.app.frp.manager.server.dto.auth.UserInfoDTO;
import zephyr.app.frp.manager.server.entity.AppUser;
import zephyr.app.frp.manager.server.repository.SessionRepository;
import zephyr.app.frp.manager.server.repository.UserRepository;

/**
 * 账号与会话业务：首次初始化、登录、登出、当前用户、改资料、改密码。
 * 安全约定：
 * 1) 密码只以 PBKDF2 哈希入库，任何响应都不返回哈希；
 * 2) 登录失败统一提示「用户名或密码错误」，不区分账号是否存在；
 * 3) 登录成功顺带清理过期会话，避免表无限增长；
 * 4) 改密码必须校验当前密码，成功后只保留当前会话（其它设备需重新登录）。
 *
 * @author BREEZE
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    /** 昵称长度上限（与前端一致） */
    private static final int DISPLAY_NAME_MAX_LENGTH = 32;

    private final UserRepository userRepository;
    private final SessionRepository sessionRepository;
    private final TokenService tokenService;
    private final LoginThrottle loginThrottle;

    public AuthService(
            UserRepository userRepository,
            SessionRepository sessionRepository,
            TokenService tokenService,
            LoginThrottle loginThrottle) {
        this.userRepository = userRepository;
        this.sessionRepository = sessionRepository;
        this.tokenService = tokenService;
        this.loginThrottle = loginThrottle;
    }

    /** 是否已完成初始化 + 已初始化的账号名（前端据此分流 setup / login） */
    public AuthStatusDTO status() {
        final long count = userRepository.count();
        final String username = count > 0
                ? userRepository.findFirst().map(AppUser::getUsername).orElse(null)
                : null;
        return new AuthStatusDTO(count > 0, username);
    }

    /**
     * 首次初始化管理员账号，成功后直接下发会话（省去再登录一次）。
     * 仅在账号表为空时允许执行，避免被重复初始化覆盖。
     */
    @Transactional
    public LoginResultDTO setup(SetupRequest request, String userAgent) {
        if (userRepository.count() > 0) {
            throw BizException.conflict("管理端已完成初始化，请直接登录");
        }
        final String username = normalizeUsername(request == null ? null : request.getUsername());
        final String password = request == null ? null : request.getPassword();
        if (!PasswordHasher.isAcceptable(password)) {
            throw BizException.badRequest("密码需至少 8 位，且同时包含字母和数字");
        }
        final String displayName = resolveDisplayName(request == null ? null : request.getDisplayName(), username);
        final long now = TimeUtils.nowMillis();
        final long userId = userRepository.insert(username, PasswordHasher.hash(password), displayName, now);
        log.info("管理端初始化完成，账号: {}", username);
        final AppUser created = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalStateException("账号写入后读取失败: " + userId));
        return issueSession(created, userAgent, now);
    }

    /**
     * 账号密码登录。
     * 1) 参数非空校验；2) 查账号并校验哈希；3) 更新最近登录时间；4) 签发会话。
     */
    @Transactional
    public LoginResultDTO login(LoginRequest request, String userAgent, String clientIp) {
        final String username = normalizeUsername(request == null ? null : request.getUsername());
        final String password = request == null || request.getPassword() == null ? "" : request.getPassword();
        // 先查限流：被锁定时直接 429，连密码都不校验（避免继续消耗尝试次数）
        loginThrottle.checkAllowed(username, clientIp);
        if (username.isEmpty() || password.isEmpty()) {
            throw BizException.badRequest("请输入用户名和密码");
        }
        final AppUser user = userRepository.findByUsername(username).orElse(null);
        if (user == null || !PasswordHasher.matches(password, user.getPasswordHash())) {
            loginThrottle.onFailure(username, clientIp);
            throw BizException.unauthorized("用户名或密码错误");
        }
        loginThrottle.onSuccess(username, clientIp);
        final long now = TimeUtils.nowMillis();
        userRepository.touchLastLogin(user.getId(), now);
        sessionRepository.deleteExpired(now);
        user.setLastLoginAt(now);
        log.info("账号登录成功: {}", username);
        return issueSession(user, userAgent, now);
    }

    /** 登出：吊销当前 token（token 不存在也视为成功） */
    @Transactional
    public void logout(String token) {
        if (token != null && !token.isEmpty()) {
            sessionRepository.deleteByToken(token);
        }
    }

    /** 当前登录用户信息（由拦截器写入 CurrentUser） */
    public UserInfoDTO currentUser() {
        final AppUser user = CurrentUser.get();
        if (user == null) {
            throw BizException.unauthorized("未登录或登录已失效，请重新登录");
        }
        return toUserInfo(user);
    }

    /**
     * 修改账号资料：用户名（登录名）与昵称（展示名）。
     * 1) 取当前登录用户；2) 用户名格式与唯一性校验（排除自己）；
     * 3) 昵称留空回退用户名；4) 落库并返回最新资料。
     */
    @Transactional
    public UserInfoDTO updateProfile(ProfileUpdateRequest request) {
        final AppUser current = requireCurrentUser();
        final String username = normalizeUsername(request == null ? null : request.getUsername());
        final String displayName = resolveDisplayName(
                request == null ? null : request.getDisplayName(), username);

        userRepository.findByUsername(username)
                .filter(other -> !other.getId().equals(current.getId()))
                .ifPresent(other -> {
                    throw BizException.conflict("该用户名已被占用，请换一个");
                });

        userRepository.updateProfile(current.getId(), username, displayName);
        log.info("账号资料已更新: id={}, username={}", current.getId(), username);
        return toUserInfo(userRepository.findById(current.getId())
                .orElseThrow(() -> new IllegalStateException("账号更新后读取失败: " + current.getId())));
    }

    /**
     * 修改密码。
     * 1) 校验当前密码（错误用 400，避免前端把 401 当成登录失效而踢出）；
     * 2) 校验新密码强度且不得与旧密码相同；
     * 3) 更新哈希；4) 注销除当前会话外的其它会话。
     */
    @Transactional
    public void changePassword(PasswordChangeRequest request, String currentToken) {
        final AppUser current = requireCurrentUser();
        final String currentPassword = request == null || request.getCurrentPassword() == null
                ? "" : request.getCurrentPassword();
        final String newPassword = request == null || request.getNewPassword() == null
                ? "" : request.getNewPassword();
        if (currentPassword.isEmpty() || newPassword.isEmpty()) {
            throw BizException.badRequest("请输入当前密码与新密码");
        }
        if (!PasswordHasher.matches(currentPassword, current.getPasswordHash())) {
            throw BizException.badRequest("当前密码不正确");
        }
        if (!PasswordHasher.isAcceptable(newPassword)) {
            throw BizException.badRequest("新密码需至少 8 位，且同时包含字母和数字");
        }
        if (currentPassword.equals(newPassword)) {
            throw BizException.badRequest("新密码不能与当前密码相同");
        }

        userRepository.updatePassword(current.getId(), PasswordHasher.hash(newPassword));
        if (currentToken != null && !currentToken.isEmpty()) {
            final int revoked = sessionRepository.deleteByUserIdExceptToken(current.getId(), currentToken);
            log.info("密码已修改，注销其它会话 {} 个", revoked);
        }
    }

    /** 取当前登录用户，未登录抛 401 */
    private AppUser requireCurrentUser() {
        final AppUser user = CurrentUser.get();
        if (user == null) {
            throw BizException.unauthorized("未登录或登录已失效，请重新登录");
        }
        return user;
    }

    /** 昵称规范化：空 → 用用户名；超长直接拒绝（前端同步限制） */
    private String resolveDisplayName(String raw, String username) {
        final String name = raw == null ? "" : raw.trim();
        if (name.isEmpty()) {
            return username;
        }
        if (name.length() > DISPLAY_NAME_MAX_LENGTH) {
            throw BizException.badRequest("昵称不能超过 " + DISPLAY_NAME_MAX_LENGTH + " 个字符");
        }
        return name;
    }

    /** 创建会话并组装返回体 */
    private LoginResultDTO issueSession(AppUser user, String userAgent, long now) {
        final String token = tokenService.newToken();
        sessionRepository.insert(token, user.getId(), now, tokenService.expiryAt(now), userAgent);
        return new LoginResultDTO(token, toUserInfo(user));
    }

    /** 用户名规范化 + 规则校验（3-32 位字母/数字/下划线，与前端一致） */
    private String normalizeUsername(String raw) {
        final String username = raw == null ? "" : raw.trim();
        if (!username.matches("^[a-zA-Z0-9_]{3,32}$")) {
            throw BizException.badRequest("用户名需为 3-32 位字母、数字或下划线");
        }
        return username;
    }

    /** 实体 → 展示 DTO（剔除哈希，时间格式化为可读字符串） */
    private UserInfoDTO toUserInfo(AppUser user) {
        return UserInfoDTO.builder()
                .id(user.getId())
                .username(user.getUsername())
                .displayName(user.getDisplayName())
                .createdAt(TimeUtils.format(user.getCreatedAt()))
                .lastLoginAt(TimeUtils.format(user.getLastLoginAt()))
                .build();
    }
}
