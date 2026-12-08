package zephyr.app.frp.manager.server.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import zephyr.app.frp.manager.common.enums.AppResponseCode;
import zephyr.app.frp.manager.common.exception.BizException;
import zephyr.app.frp.manager.common.util.TimeUtils;
import zephyr.app.frp.manager.server.dto.monitor.RemotePanelDTO;
import zephyr.app.frp.manager.server.dto.monitor.RemotePanelProbeDTO;
import zephyr.app.frp.manager.server.dto.monitor.RemotePanelSaveRequest;
import zephyr.app.frp.manager.server.entity.FrpRemotePanel;
import zephyr.app.frp.manager.server.frp.admin.AdminApiException;
import zephyr.app.frp.manager.server.frp.admin.AdminEndpoint;
import zephyr.app.frp.manager.server.frp.admin.FrpAdminClient;
import zephyr.app.frp.manager.server.frp.admin.RemotePanelValidator;
import zephyr.app.frp.manager.server.repository.FrpRemotePanelRepository;

/**
 * 远程 frps 面板管理：给「frps 跑在别的服务器（常见是 docker）」的场景配一份面板访问信息，
 * 运行监控拿它当本地运行实例的替代目标。
 *
 * 职责边界：
 * - 只管「面板怎么连」（地址/端口/TLS/账号密码），不涉及 frps 配置内容与进程；
 * - 密码只存服务端、只用于建请求，对外 DTO 只给 hasPassword；
 * - 「测试连接」拿当前表单里的值直接打面板，避免存完才发现端口/密码写错。
 *
 * @author BREEZE
 */
@Service
public class RemotePanelService {

    private static final Logger log = LoggerFactory.getLogger(RemotePanelService.class);

    private final FrpRemotePanelRepository repository;
    private final FrpAdminClient adminClient;

    public RemotePanelService(FrpRemotePanelRepository repository, FrpAdminClient adminClient) {
        this.repository = repository;
        this.adminClient = adminClient;
    }

    /** 全部远程端（列表页直接渲染） */
    public List<RemotePanelDTO> list() {
        final List<RemotePanelDTO> result = new ArrayList<>();
        for (FrpRemotePanel panel : repository.findAll()) {
            result.add(toDTO(panel));
        }
        return result;
    }

    /** 按 id 取实体（监控用）；不存在返回空 */
    public Optional<FrpRemotePanel> find(Long id) {
        return id == null ? Optional.empty() : repository.findById(id);
    }

    /** 实体 → 面板访问端点（凭据只在这里流转） */
    public AdminEndpoint endpointOf(FrpRemotePanel panel) {
        return new AdminEndpoint(panel.getHost(), panel.getPort(), panel.getUsername(),
                panel.getPassword(), panel.isTls());
    }

    /** 新增远程端：校验字段、名称查重，密码原样入库 */
    @Transactional
    public RemotePanelDTO create(RemotePanelSaveRequest request) {
        final String name = validate(request, null);
        final FrpRemotePanel panel = FrpRemotePanel.builder()
                .name(name)
                .host(request.getHost().trim())
                .port(request.getPort())
                .tls(request.isTls())
                .username(trimToNull(request.getUsername()))
                .password(trimToNull(request.getPassword()))
                .remark(trimToNull(request.getRemark()))
                .build();
        final long id = repository.insert(panel, TimeUtils.nowMillis());
        log.info("新增远程 frps 面板: id={}, name={}, panel={}", id, panel.getName(), panel.getHost());
        return toDTO(findOrFail(id, "远程端写入后读取失败"));
    }

    /**
     * 编辑远程端：role 之类的概念不存在，全部字段可改。
     * 密码留空 = 沿用旧密码（前端不回显明文）；要清空就同时把用户名清空。
     */
    @Transactional
    public RemotePanelDTO update(long id, RemotePanelSaveRequest request) {
        final FrpRemotePanel existing = findOrFail(id, "远程端不存在");
        final String name = validate(request, id);
        final String password = trimToNull(request.getPassword()) != null
                ? request.getPassword().trim()
                : existing.getPassword();
        final FrpRemotePanel panel = FrpRemotePanel.builder()
                .id(id)
                .name(name)
                .host(request.getHost().trim())
                .port(request.getPort())
                .tls(request.isTls())
                .username(trimToNull(request.getUsername()))
                .password(password)
                .remark(trimToNull(request.getRemark()))
                .build();
        repository.update(panel, TimeUtils.nowMillis());
        log.info("更新远程 frps 面板: id={}, name={}", id, panel.getName());
        return toDTO(findOrFail(id, "远程端更新后读取失败"));
    }

    /** 删除远程端（纯配置，没有副作用） */
    @Transactional
    public void delete(long id) {
        final FrpRemotePanel existing = findOrFail(id, "远程端不存在");
        repository.delete(id);
        log.info("删除远程 frps 面板: id={}, name={}", id, existing.getName());
    }

    /**
     * 测试连接：用请求里的值（密码留空时回退到库里已存的密码）打一次面板 serverinfo。
     * 失败不抛异常——这个接口的意义就是把原因说清楚。
     */
    public RemotePanelProbeDTO test(RemotePanelSaveRequest request) {
        final List<String> errors = RemotePanelValidator.validate(request);
        if (!errors.isEmpty()) {
            return RemotePanelProbeDTO.builder()
                    .ok(false)
                    .message(String.join("；", errors))
                    .build();
        }
        // 密码留空 + 编辑已有远程端 → 用库里存的密码试连
        String password = trimToNull(request.getPassword());
        if (password == null && request.getId() != null) {
            password = repository.findById(request.getId())
                    .map(FrpRemotePanel::getPassword)
                    .orElse(null);
        }
        final AdminEndpoint endpoint = new AdminEndpoint(request.getHost().trim(), request.getPort(),
                request.getUsername(), password, request.isTls());
        try {
            final Map<String, Object> server = adminClient.serverInfo(endpoint);
            return RemotePanelProbeDTO.builder()
                    .ok(true)
                    .message("连接成功" + (server.get("version") == null ? "" : "，frps " + server.get("version")))
                    .panelUrl(endpoint.displayUrl())
                    .server(server)
                    .build();
        } catch (AdminApiException ex) {
            return RemotePanelProbeDTO.builder()
                    .ok(false)
                    .message(ex.getMessage())
                    .panelUrl(endpoint.displayUrl())
                    .build();
        }
    }

    /** 校验 + 名称查重，返回规范化后的名称 */
    private String validate(RemotePanelSaveRequest request, Long excludeId) {
        final List<String> errors = RemotePanelValidator.validate(request);
        if (!errors.isEmpty()) {
            throw BizException.badRequest(String.join("；", errors));
        }
        final String name = request.getName().trim();
        repository.findByName(name)
                .filter(other -> excludeId == null || !other.getId().equals(excludeId))
                .ifPresent(other -> {
                    throw BizException.conflict("已存在同名的远程端：" + name);
                });
        return name;
    }

    /** 实体 → DTO（不带密码） */
    private RemotePanelDTO toDTO(FrpRemotePanel panel) {
        final AdminEndpoint endpoint = endpointOf(panel);
        return RemotePanelDTO.builder()
                .id(panel.getId())
                .name(panel.getName())
                .host(panel.getHost())
                .port(panel.getPort())
                .tls(panel.isTls())
                .username(panel.getUsername())
                .hasPassword(panel.getPassword() != null && !panel.getPassword().isEmpty())
                .remark(panel.getRemark())
                .panelUrl(endpoint.displayUrl())
                .build();
    }

    /** 按 id 取实体，不存在抛 404 */
    private FrpRemotePanel findOrFail(long id, String message) {
        return repository.findById(id)
                .orElseThrow(() -> new BizException(AppResponseCode.NOT_FOUND, message));
    }

    /** null 安全 trim → 空串返回 null（库里保持 null 更干净） */
    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        final String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
