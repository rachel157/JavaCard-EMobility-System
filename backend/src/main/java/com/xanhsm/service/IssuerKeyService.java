package com.xanhsm.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Quản lý cặp khóa RSA-1024 của Hệ thống phát hành Xanh-SM (Issuer Keypair).
 * - Public Key được nạp xuống EEPROM của thẻ khi phát hành (INS 0x07).
 * - Private Key chỉ nằm trên Server (lưu mã hóa AES-256-GCM trong bảng system_keys),
 *   dùng để ký các lệnh quản trị (Mở khóa PIN, Nạp tiền, Đổi hạng, Xóa thẻ) kèm cardNonce 16B của chip.
 */
@Service
public class IssuerKeyService {

    private static final String KEY_NAME = "ISSUER_RSA_1024";

    private final JdbcTemplate jdbcTemplate;
    private final PukCryptoService cryptoService;
    private volatile KeyPair cachedKeyPair;

    public IssuerKeyService(JdbcTemplate jdbcTemplate, PukCryptoService cryptoService) {
        this.jdbcTemplate = jdbcTemplate;
        this.cryptoService = cryptoService;
    }

    public Map<String, Object> getPublicKeyInfo() {
        RSAPublicKey pub = (RSAPublicKey) getOrInitKeyPair().getPublic();
        byte[] encoded = pub.getEncoded();
        String fingerprint;
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(encoded);
            StringBuilder sb = new StringBuilder(hash.length * 3);
            for (int i = 0; i < hash.length; i++) {
                if (i > 0) sb.append(':');
                sb.append(String.format("%02X", hash[i]));
            }
            fingerprint = sb.toString();
        } catch (Exception ex) {
            throw new IllegalStateException("Không thể tính SHA-256 fingerprint của khóa Issuer.", ex);
        }
        byte[] mod = stripLeadingZero(pub.getModulus().toByteArray());
        StringBuilder modPreview = new StringBuilder();
        int previewLen = Math.min(16, mod.length);
        for (int i = 0; i < previewLen; i++) {
            modPreview.append(String.format("%02X", mod[i]));
        }

        Map<String, Object> info = new LinkedHashMap<>();
        info.put("keyName", KEY_NAME);
        info.put("algorithm", "RSA");
        info.put("keySizeBits", pub.getModulus().bitLength());
        info.put("signatureAlgorithm", "SHA1withRSA");
        info.put("storageProtection", "AES-256-GCM (Server)");
        info.put("fingerprintSha256", fingerprint);
        info.put("publicKeyBase64", Base64.getEncoder().encodeToString(encoded));
        info.put("modulusHexPreview", modPreview.toString() + "...");
        return info;
    }

    public byte[] getPublicKeyApduPayload() {
        RSAPublicKey pub = (RSAPublicKey) getOrInitKeyPair().getPublic();
        byte[] mod = stripLeadingZero(pub.getModulus().toByteArray());
        byte[] exp = stripLeadingZero(pub.getPublicExponent().toByteArray());

        ByteArrayOutputStream out = new ByteArrayOutputStream(4 + mod.length + exp.length);
        out.write((mod.length >> 8) & 0xFF);
        out.write(mod.length & 0xFF);
        out.write(mod, 0, mod.length);
        out.write((exp.length >> 8) & 0xFF);
        out.write(exp.length & 0xFF);
        out.write(exp, 0, exp.length);
        return out.toByteArray();
    }

    public byte[] signAdminCommand(byte[] cardUid16, byte ins, byte[] cmdData, byte[] cardNonce16) {
        try {
            ByteArrayOutputStream payload = new ByteArrayOutputStream(64);
            payload.write(cardUid16, 0, 16);
            payload.write(ins);
            if (cmdData != null && cmdData.length > 0) {
                payload.write(cmdData, 0, cmdData.length);
            }
            payload.write(cardNonce16, 0, 16);

            Signature signer = Signature.getInstance("SHA1withRSA");
            signer.initSign(getOrInitKeyPair().getPrivate());
            signer.update(payload.toByteArray());
            return signer.sign();
        } catch (Exception ex) {
            throw new IllegalStateException("Không thể ký số lệnh quản trị bằng khóa Issuer RSA.", ex);
        }
    }

    private KeyPair getOrInitKeyPair() {
        KeyPair kp = cachedKeyPair;
        if (kp != null) {
            return kp;
        }
        synchronized (this) {
            if (cachedKeyPair != null) {
                return cachedKeyPair;
            }
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT public_key_b64, private_key_enc FROM system_keys WHERE key_name = ?",
                    KEY_NAME
            );
            if (!rows.isEmpty()) {
                try {
                    String pubB64 = String.valueOf(rows.get(0).get("public_key_b64"));
                    String privEnc = String.valueOf(rows.get(0).get("private_key_enc"));
                    String privB64 = cryptoService.decryptPuk(KEY_NAME, privEnc);
                    KeyFactory kf = KeyFactory.getInstance("RSA");
                    PublicKey pub = kf.generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(pubB64)));
                    PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(privB64)));
                    cachedKeyPair = new KeyPair(pub, priv);
                    return cachedKeyPair;
                } catch (Exception ex) {
                    throw new IllegalStateException("Không thể giải mã cặp khóa Issuer RSA từ CSDL.", ex);
                }
            }

            try {
                KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
                kpg.initialize(1024);
                KeyPair generated = kpg.generateKeyPair();
                String pubB64 = Base64.getEncoder().encodeToString(generated.getPublic().getEncoded());
                String privB64 = Base64.getEncoder().encodeToString(generated.getPrivate().getEncoded());
                String privEnc = cryptoService.encryptPuk(KEY_NAME, privB64);

                jdbcTemplate.update(
                        "INSERT INTO system_keys (key_name, public_key_b64, private_key_enc) VALUES (?, ?, ?)",
                        KEY_NAME, pubB64, privEnc
                );
                cachedKeyPair = generated;
                return cachedKeyPair;
            } catch (Exception ex) {
                throw new IllegalStateException("Không thể khởi tạo cặp khóa Issuer RSA-1024.", ex);
            }
        }
    }

    private static byte[] stripLeadingZero(byte[] bytes) {
        if (bytes.length > 1 && bytes[0] == 0) {
            return Arrays.copyOfRange(bytes, 1, bytes.length);
        }
        return bytes;
    }
}
