package zephyr.app.frp.manager.common.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * 密码哈希：只用 JDK 自带 PBKDF2-HMAC-SHA256，不引入额外安全依赖。
 * 存储格式：pbkdf2$迭代次数$盐(Base64)$摘要(Base64)，盐与迭代次数一并保存，
 * 后续调高迭代次数也能校验老密码。
 *
 * @author BREEZE
 */
public final class PasswordHasher {

    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final String PREFIX = "pbkdf2";
    private static final int ITERATIONS = 120_000;
    private static final int SALT_BYTES = 16;
    private static final int KEY_BITS = 256;
    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordHasher() {
    }

    /** 生成可入库的哈希串（每次随机盐） */
    public static String hash(String rawPassword) {
        final byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        final byte[] digest = digest(rawPassword, salt, ITERATIONS);
        final Base64.Encoder encoder = Base64.getEncoder();
        return PREFIX + "$" + ITERATIONS + "$" + encoder.encodeToString(salt) + "$" + encoder.encodeToString(digest);
    }

    /** 校验明文与库中哈希是否匹配；格式不合法一律视为不匹配 */
    public static boolean matches(String rawPassword, String stored) {
        if (rawPassword == null || stored == null) {
            return false;
        }
        final String[] parts = stored.split("\\$");
        if (parts.length != 4 || !PREFIX.equals(parts[0])) {
            return false;
        }
        try {
            final int iterations = Integer.parseInt(parts[1]);
            final Base64.Decoder decoder = Base64.getDecoder();
            final byte[] salt = decoder.decode(parts[2]);
            final byte[] expected = decoder.decode(parts[3]);
            final byte[] actual = digest(rawPassword, salt, iterations);
            // 定长比较，避免因提前返回泄露前缀信息
            return MessageDigest.isEqual(expected, actual);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    /** PBKDF2 派生（内部方法：盐/迭代次数由调用方给出，保证校验时与生成时一致） */
    private static byte[] digest(String rawPassword, byte[] salt, int iterations) {
        final PBEKeySpec spec = new PBEKeySpec(rawPassword.toCharArray(), salt, iterations, KEY_BITS);
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).getEncoded();
        } catch (Exception ex) {
            throw new IllegalStateException("密码哈希计算失败", ex);
        } finally {
            spec.clearPassword();
        }
    }

    /** 明文是否属于「足够安全」的密码（≥8 位且同时含字母与数字），前后端规则保持一致 */
    public static boolean isAcceptable(String rawPassword) {
        if (rawPassword == null || rawPassword.length() < 8) {
            return false;
        }
        final boolean hasLetter = rawPassword.chars().anyMatch(Character::isLetter);
        final boolean hasDigit = rawPassword.chars().anyMatch(Character::isDigit);
        return hasLetter && hasDigit && rawPassword.getBytes(StandardCharsets.UTF_8).length <= 128;
    }
}
