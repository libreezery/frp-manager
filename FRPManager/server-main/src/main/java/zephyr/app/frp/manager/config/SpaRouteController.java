package zephyr.app.frp.manager.config;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 前端打包进 {@code static/} 后，把「浏览器直接访问 / 刷新某个前端路由」交回给 SPA 自己处理。
 *
 * 为什么需要：前端用的是 history 路由（`createWebHistory`），用户按 F5 刷新 `/monitor` 这类地址时，
 * 后端既没有对应静态文件、也没有对应接口，默认会返回 404。这里把它转发到 index.html，
 * 前端路由就能正常接管。
 *
 * 为什么显式列路径，而不是写 `/**` 或 `/{path}` 通配：
 * 1) `/**` 会把「/api 下不存在的接口」也变成一段 HTML，前端拿去做 JSON 解析会报莫名其妙的错，
 *    排查时很难想到是「404 返回了网页」；
 * 2) 通配规则容易和静态资源（含 `.` 的路径）、Boot 的 `/error` 之类的内置映射打架，
 *    出问题是隐性的。路径只有这么几个，写清楚最省事。
 *
 * 维护提示：新增前端页面（router/index.js 里加一条）时，把路径同步加到下面的注解里，
 * 否则用户刷新该页面会看到 404。
 *
 * @author BREEZE
 */
@Controller
public class SpaRouteController {

    /** 把前端路由转给 index.html（静态资源与 /api 不在此列，不会被影响） */
    @GetMapping({
        "/setup",
        "/login",
        "/servers",
        "/clients",
        "/proxies",
        "/monitor",
        "/settings"
    })
    public String forwardToIndex() {
        // forward 会再经过 DispatcherServlet，由默认的静态资源处理返回 static/index.html
        return "forward:/index.html";
    }
}
