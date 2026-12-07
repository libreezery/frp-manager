package zephyr.app.frp.manager.server.auth;

import zephyr.app.frp.manager.server.entity.AppUser;

/**
 * 当前请求的登录用户（ThreadLocal）。
 * 由 AuthInterceptor 在 preHandle 写入、afterCompletion 清理，
 * Service 层需要「谁在操作」时直接取，不必层层透传参数。
 * 注意：异步线程/线程池内不可用，@Async 场景需显式传递。
 *
 * @author BREEZE
 */
public final class CurrentUser {

    private static final ThreadLocal<AppUser> HOLDER = new ThreadLocal<>();

    private CurrentUser() {
    }

    /** 写入当前登录用户 */
    public static void set(AppUser user) {
        HOLDER.set(user);
    }

    /** 取当前登录用户；未登录返回 null（正常流程下拦截器已保证非空） */
    public static AppUser get() {
        return HOLDER.get();
    }

    /** 清理，避免线程复用时串号 */
    public static void clear() {
        HOLDER.remove();
    }
}
