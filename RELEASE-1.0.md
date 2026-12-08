# FRP 管理器 1.0

**版本号：`2026120701`**（= 2026-12-07 第 1 版）
首个正式版本：在网页里管理 frps / frpc 的程序、配置与进程，不用再手改 toml、手敲启动命令、手动 `ps` 查进程。

---

## 亮点

- **一键启停，多套配置并行** —— 每套配置一张卡，直接运行/停止；同一角色可同时跑多套（不同端口、不同服务器），互不影响。卡片上显示 PID、已运行时长、上次结果。
- **配置两种来源，也能互相转换** —— 用现成的本地 toml/json（管理台只读不改），或在网页表单里填；已有配置文件可一键「用表单编辑」，内容载入表单接管（原文件保留不动）。
- **起不来就说人话** —— 启动静置 1.2 秒判定失败，把 token 不一致 / 端口被占 / 连接被拒 / 域名解析失败等情况翻成一句可执行建议，并附日志尾巴。
- **挂了自动拉起** —— 非用户停止地退出会自动重启（次数上限可配）；管理台重启后自动接管仍在运行的进程。
- **运行监控（对接 frps 内置面板）** —— 代理在线状态、当前连接数、今日流量（类型分布饼图、Top8 柱状图、单代理按天趋势），20 秒自动刷新；支持开启了 TLS 的面板。
- **代理规则一处看全** —— 所有客户端配置里的 `[[proxies]]` 按配置分组汇总，可搜索、可跳转编辑。
- **端口冲突提前拦** —— 启动前比对 frps 的全部监听端口（bindPort / vhostHTTPPort / vhostHTTPSPort / kcpBindPort / quicBindPort / webServer.port）与 frpc 的 `remotePort`，撞了直接说清是哪两个字段冲突。
- **数据一个目录装下** —— 账号、配置、上传的程序、日志都在同一个数据根目录；备份=拷走该目录，换机器同理，也支持在线迁移。
- **版本可追溯** —— 启动时自动把版本与启动时间写入启动日志、`<数据根目录>/runtime-info.json`，并提供 `GET /api/system/info` 查询。

## 界面

| 页面 | 用途 |
|---|---|
| 概览 | 运行状态总览、配置运行网格、最近启停记录（可一键再次运行） |
| 服务端管理 / 客户端管理 | 配置档案的增删改查与启停 |
| 代理总览 | 所有客户端代理规则汇总 |
| 运行监控 | 代理状态、连接数、流量与趋势 |
| 系统设置 | 数据位置、frps/frpc 程序路径（手填/选择/上传）、账号 |

---

## 环境要求

| 项 | 要求 |
|---|---|
| JDK | 11 或更高 |
| Maven | 3.6+ |
| Node.js | 18+（仅构建前端时需要） |
| 包管理器 | Yarn（仓库带 `yarn.lock`），npm 也可 |
| 平台 | Windows / Linux / macOS |

前端三个主要依赖（axios / echarts / naive-ui）以本地 tgz 形式随仓库提供，不用从 registry 拉这三个包。

---

## 快速开始

1. **启动后端**：用 IDEA 打开 `FRPManager`，运行 `zephyr.app.frp.manager.MainApplication`（监听 7030）。
2. **启动前端**：`cd web_frp_manager && yarn install && yarn dev`，浏览器打开 `http://localhost:5173`。
3. **首次使用**：创建管理员账号 → 选择数据存放位置 → 在「系统设置」登记 frps / frpc 程序（可手填路径、弹窗选择或直接上传）。

> 仓库里 `FRPManager/server-main/src/main/resources/static/` 已包含构建好的前端产物，所以后端启动后直接访问 `http://localhost:7030/` 也能用（不必再起 Vite）。

## 打包成单个 jar（可选）

当前 `pom.xml` 尚未声明 `spring-boot-maven-plugin`，`mvn package` 产出的是普通 jar，**不能** `java -jar` 直接运行。要打成可执行 jar，需要：

```xml
<!-- FRPManager/server-main/pom.xml 的 <build><plugins> 中 -->
<plugin>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-maven-plugin</artifactId>
</plugin>
```

之后 `mvn -f FRPManager/pom.xml clean package`，产物在 `server-main/target/`，`java -jar` 即可启动（前端已打进 `static`）。

---

## 本版本包含

- 账号与鉴权：首次初始化、登录、会话（默认 7 天）、改昵称/用户名/密码、登录失败限流（5 次锁 5 分钟）
- 数据根目录：首次选择、在线迁移（复制语义，旧目录保留）、`app.root.dir` 运维锁定
- 程序管理：手填路径 / 本机文件对话框 / 浏览器上传（识别 ELF·PE·Mach-O，架构不匹配仅告警）
- 配置档案：本地文件（toml/json/yaml，只读）与表单生成（落盘 JSON，未覆盖的高级字段原样保留）
- 配置库：生成的配置可另存复用，脱离数据库也能备份/手改
- 进程管理：一档案一进程、并行多套、优雅停止（8 秒后强杀）、崩溃自动重启、启动恢复、日志轮转（每档案 5 份）
- 端口互斥预检：frps 监听端口 + frpc `remotePort`（含「同一台 frps 上 remotePort 唯一」判定）
- 运行监控：frps 面板对接（serverinfo / 代理状态 / 按天流量），面板 TLS 支持
- 版本记录：启动日志 + `runtime-info.json` + `/api/system/info`

## 已知限制

- 日志只保留每档案最近 5 份，只能看日志尾部，无历史列表/下载
- 改了配置需要手动停再启（界面不会自动重启）
- 无配置导出/导入，换机器靠拷贝数据根目录
- 单账号，无成员与权限区分
- 端口预检不覆盖操作系统层面的端口占用、frps 的 `allowPorts` 范围限制
- 运行监控只有面板提供的今日累计与按天流量，不做历史采样、不做多实例汇总对比
- 打包能力需自行处理（见上节）

## 后续计划

日志中心（历史列表/下载/清理）、一键部署包（内置打包插件 + 静态托管）、配置导出导入、frp 版本识别与升级提示、失败通知（webhook）、多用户与权限。

---

## 如何确认运行版本

```bash
# 启动日志
后端已启动 · 版本 1.0 · 版本号 2026120701（2026-12-07 第 1 版）· 启动时间 … · Java … · …

# 数据根目录下的存档
cat <数据根目录>/runtime-info.json

# 接口（需登录）
GET /api/system/info   → { versionName, versionCode, versionLabel, startedAt, uptime, … }
```

版本号格式 `yyyyMMddNN`：`2026120701` 读作“2026-12-07 第 1 版”。配置项在 `application.properties` 的 `app.version.name` / `app.version.code`。

## 许可证

MIT，见 [LICENSE](LICENSE)。
