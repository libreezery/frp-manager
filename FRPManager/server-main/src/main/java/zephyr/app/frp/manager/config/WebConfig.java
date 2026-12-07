package zephyr.app.frp.manager.config;

import java.util.Arrays;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import zephyr.app.frp.manager.server.auth.AuthInterceptor;

/**
 * Web 层配置：跨域 + 鉴权拦截器注册。
 * 1) 跨域来源从 app.cors.allowed-origins 读取（开发期是 Vite 的 5173）；
 *    若前端通过 Vite 代理访问，浏览器视角是同源，这里的配置只是兜底；
 * 2) 拦截器覆盖 /api/**，放行初始化状态、初始化、登录三个接口。
 *
 * @author BREEZE
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    /** 免登录接口：初始化探测、初始化提交、登录 */
    private static final String[] PUBLIC_PATHS = {
        "/api/auth/status", "/api/auth/setup", "/api/auth/login"
    };

    private final AuthInterceptor authInterceptor;
    private final String[] allowedOrigins;

    public WebConfig(AuthInterceptor authInterceptor,
                     @Value("${app.cors.allowed-origins:http://localhost:5173}") String allowedOrigins) {
        this.authInterceptor = authInterceptor;
        this.allowedOrigins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toArray(String[]::new);
    }

    /** 跨域：允许配置的前端来源携带 Authorization 头访问 /api/** */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .exposedHeaders("Authorization")
                .allowCredentials(true)
                .maxAge(3600);
    }

    /** 注册鉴权拦截器 */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/api/**")
                .excludePathPatterns(PUBLIC_PATHS);
    }
}
