package zephyr.app.frp.manager.server.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import zephyr.app.frp.manager.common.dto.AppResponse;
import zephyr.app.frp.manager.common.enums.AppResponseCode;
import zephyr.app.frp.manager.common.util.TimeUtils;
import zephyr.app.frp.manager.server.entity.AppUser;
import zephyr.app.frp.manager.server.entity.UserSession;
import zephyr.app.frp.manager.server.repository.SessionRepository;
import zephyr.app.frp.manager.server.repository.UserRepository;

/**
 * 鉴权拦截器：校验 Authorization: Bearer &lt;token&gt;。
 * 1) CORS 预检（OPTIONS）直接放行，否则浏览器拿不到跨域响应；
 * 2) 会话有效则把用户放入 CurrentUser，供 Service 使用；
 * 3) 校验失败写 401 + 统一响应体，前端据此清登录态并跳登录页。
 *
 * @author BREEZE
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    private static final String HEADER = "Authorization";
    private static final String PREFIX = "Bearer ";

    private final SessionRepository sessionRepository;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;

    public AuthInterceptor(
            SessionRepository sessionRepository, UserRepository userRepository, ObjectMapper objectMapper) {
        this.sessionRepository = sessionRepository;
        this.userRepository = userRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        final String token = resolveToken(request);
        if (token != null) {
            final Optional<UserSession> session = sessionRepository.findValid(token, TimeUtils.nowMillis());
            if (session.isPresent()) {
                final Optional<AppUser> user = userRepository.findById(session.get().getUserId());
                if (user.isPresent()) {
                    CurrentUser.set(user.get());
                    return true;
                }
            }
        }
        writeUnauthorized(response);
        return false;
    }

    /** 请求结束清理线程上下文（含异常分支） */
    @Override
    public void afterCompletion(
            HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        CurrentUser.clear();
    }

    /** 从 Authorization 头解析 token；格式不符返回 null */
    private String resolveToken(HttpServletRequest request) {
        final String header = request.getHeader(HEADER);
        if (header == null || !header.startsWith(PREFIX)) {
            return null;
        }
        final String token = header.substring(PREFIX.length()).trim();
        return token.isEmpty() ? null : token;
    }

    /** 输出 401：HTTP 状态与业务码同时置 401，前端拦截器只看 HTTP 状态 */
    private void writeUnauthorized(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        final AppResponse<Object> body =
                AppResponse.response(AppResponseCode.UNAUTHORIZED, "未登录或登录已失效，请重新登录", null);
        response.getWriter().write(objectMapper.writeValueAsString(body));
    }
}
