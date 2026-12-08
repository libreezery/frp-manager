package zephyr.app.frp.manager.server.frp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import zephyr.app.frp.manager.common.exception.BizException;
import zephyr.app.frp.manager.common.util.WorkspacePaths;

/**
 * ExternalConfigWriter 单元测试：验证「按原格式写回 + 覆盖前备份 + 拒绝不安全目标」。
 * 用 JUnit 临时目录当数据根目录，不碰真实工作区。由用户执行 mvn test 运行。
 *
 * @author BREEZE
 */
class ExternalConfigWriterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("写回 .toml：内容变成 TOML（不是 JSON），原文件被覆盖且备份可读")
    void writeBackToml() throws IOException {
        final Path root = Files.createTempDirectory("frp-writer-toml");
        final ExternalConfigWriter writer = writer(root);
        final Path target = root.resolve("frpc.toml");
        Files.writeString(target, "serverAddr = \"old-host\"\nserverPort = 7000\n", StandardCharsets.UTF_8);

        final Map<String, Object> config = new LinkedHashMap<>();
        config.put("serverAddr", "new-host");
        config.put("serverPort", 7000);
        final Path written = writer.writeBack(target, config);

        final String text = Files.readString(written, StandardCharsets.UTF_8);
        assertTrue(text.contains("serverAddr = \"new-host\""), text);
        assertEquals("new-host", TomlLite.parse(text).rootString("serverAddr"));
        // 备份里是覆盖前的原文
        final List<String> backups = backupsOf(root.resolve("configs").resolve("backup"), "frpc.toml");
        assertEquals(1, backups.size(), "应生成 1 份备份");
        assertTrue(backups.get(0).contains("old-host"), backups.get(0));
    }

    @Test
    @DisplayName("写回 .json：内容仍是合法 JSON，且不再产生临时文件")
    void writeBackJson() throws IOException {
        final Path root = Files.createTempDirectory("frp-writer-json");
        final ExternalConfigWriter writer = writer(root);
        final Path target = root.resolve("frps.json");
        Files.writeString(target, "{\"bindPort\": 7000}", StandardCharsets.UTF_8);

        final Map<String, Object> config = new LinkedHashMap<>();
        config.put("bindPort", 7100);
        writer.writeBack(target, config);

        final Map<?, ?> parsed = objectMapper.readValue(Files.readString(target, StandardCharsets.UTF_8), Map.class);
        assertEquals(7100, parsed.get("bindPort"));
        assertTrue(leftovers(target.getParent()).isEmpty(), "不应留下临时文件");
    }

    @Test
    @DisplayName("不支持的格式/不存在的文件直接拒绝，且不动原文件")
    void rejectUnsafeTargets() throws IOException {
        final Path root = Files.createTempDirectory("frp-writer-reject");
        final ExternalConfigWriter writer = writer(root);

        final Path yaml = root.resolve("frpc.yaml");
        Files.writeString(yaml, "serverAddr: old-host\n", StandardCharsets.UTF_8);

        assertThrows(BizException.class, () -> writer.resolveWritableTarget(yaml.toString()));
        assertThrows(BizException.class, () -> writer.resolveWritableTarget(root.resolve("missing.toml").toString()));
        assertThrows(BizException.class, () -> writer.resolveWritableTarget("  "));
        assertEquals("serverAddr: old-host\n", Files.readString(yaml, StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("同一文件多次写回只保留最近 10 份备份")
    void keepLimitedBackups() throws IOException {
        final Path root = Files.createTempDirectory("frp-writer-prune");
        final ExternalConfigWriter writer = writer(root);
        final Path target = root.resolve("frpc.toml");
        Files.writeString(target, "serverPort = 7000\n", StandardCharsets.UTF_8);

        final Map<String, Object> config = new LinkedHashMap<>();
        config.put("serverPort", 7000);
        for (int i = 0; i < 12; i++) {
            writer.writeBack(target, config);
        }
        assertTrue(backupsOf(root.resolve("configs").resolve("backup"), "frpc.toml").size() <= 10);
    }

    @Test
    @DisplayName("写回前自检：含有不支持的嵌套写法时拒绝写回，原文件保持不变")
    void rejectLossyToml() throws IOException {
        final Path root = Files.createTempDirectory("frp-writer-lossy");
        final ExternalConfigWriter writer = writer(root);
        final Path target = root.resolve("frpc.toml");
        final String original = "[[proxies]]\nname = \"x\"\ntype = \"tcp\"\n";
        Files.writeString(target, original, StandardCharsets.UTF_8);

        // proxies 里嵌套对象：TomlWriter 会写成内联表，TomlLite 读回来只是字符串——丢结构，必须拒绝
        final Map<String, Object> proxy = new LinkedHashMap<>();
        proxy.put("name", "x");
        proxy.put("type", "tcp");
        final Map<String, Object> transport = new LinkedHashMap<>();
        transport.put("useEncryption", true);
        proxy.put("transport", transport);
        final Map<String, Object> config = new LinkedHashMap<>();
        config.put("proxies", List.of(proxy));

        assertThrows(BizException.class, () -> writer.writeBack(target, config));
        assertEquals(original, Files.readString(target, StandardCharsets.UTF_8));
    }

    /** 按临时根目录构造写回器（configs 默认跟随根目录） */
    private ExternalConfigWriter writer(Path root) {
        final WorkspacePaths paths = new WorkspacePaths(root.toString(), "", "", "", "", "");
        return new ExternalConfigWriter(paths, objectMapper);
    }

    /** 备份目录里该文件的备份内容（按文件名排序） */
    private List<String> backupsOf(Path backupDir, String fileName) throws IOException {
        if (!Files.isDirectory(backupDir)) {
            return List.of();
        }
        try (Stream<Path> stream = Files.list(backupDir)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().startsWith(fileName + "-"))
                    .sorted()
                    .map(path -> {
                        try {
                            return Files.readString(path, StandardCharsets.UTF_8);
                        } catch (IOException ex) {
                            return "";
                        }
                    })
                    .collect(Collectors.toList());
        }
    }

    /** 目录下的临时文件（写回应是原子的，不留残渣） */
    private List<Path> leftovers(Path dir) throws IOException {
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.filter(path -> path.getFileName().toString().endsWith(".tmp")).collect(Collectors.toList());
        }
    }
}
