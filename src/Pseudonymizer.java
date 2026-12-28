import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class Pseudonymizer {
    private final Mac mac;

    Pseudonymizer(Path keyFile) throws IOException, GeneralSecurityException {
        if (!Files.exists(keyFile)) {
            byte[] key = new byte[32];
            new SecureRandom().nextBytes(key);
            Files.write(keyFile, key);
        }
        mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(Files.readAllBytes(keyFile), "HmacSHA256"));
    }

    private byte[] hash(String s) { return mac.doFinal(s.getBytes(StandardCharsets.UTF_8)); }

    String token(String prefix, String value) {
        if (value.isEmpty()) return null;
        return prefix + "-" + HexFormat.of().formatHex(hash(prefix + ":" + value), 0, 12);
    }

    int shiftDays(String patientId) {
        byte[] h = hash("shift:" + patientId);
        int n = (((h[0] & 0xff) << 8) | (h[1] & 0xff)) % 730 - 365;
        return n >= 0 ? n + 1 : n;
    }
}
