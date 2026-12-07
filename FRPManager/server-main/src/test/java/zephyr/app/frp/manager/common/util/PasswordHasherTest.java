package zephyr.app.frp.manager.common.util;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 密码哈希单元测试：验证加盐、可校验、拒绝不合规明文。
 * 由用户执行 mvn test 运行。
 *
 * @author BREEZE
 */
class PasswordHasherTest {

    @Test
    @DisplayName("同一明文两次哈希结果不同（盐随机）且都能校验通过")
    void hashIsSaltedAndVerifiable() {
        final String raw = "Passw0rd!2026";
        final String first = PasswordHasher.hash(raw);
        final String second = PasswordHasher.hash(raw);

        assertNotEquals(first, second, "每次哈希都应使用不同盐");
        assertTrue(PasswordHasher.matches(raw, first));
        assertTrue(PasswordHasher.matches(raw, second));
    }

    @Test
    @DisplayName("密码错误或哈希格式非法时校验失败")
    void matchesRejectsWrongInput() {
        final String stored = PasswordHasher.hash("Passw0rd!2026");

        assertFalse(PasswordHasher.matches("wrong-pass1", stored));
        assertFalse(PasswordHasher.matches("Passw0rd!2026", "not-a-valid-hash"));
        assertFalse(PasswordHasher.matches(null, stored));
    }

    @Test
    @DisplayName("强度规则：至少 8 位且同时含字母与数字")
    void strengthRule() {
        assertTrue(PasswordHasher.isAcceptable("abcd1234"));
        assertFalse(PasswordHasher.isAcceptable("abcdefgh"));
        assertFalse(PasswordHasher.isAcceptable("12345678"));
        assertFalse(PasswordHasher.isAcceptable("a1"));
    }
}
