package com.example.task_api.push;

import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class VapidKeyStore {

    private static final int KEY_BYTES = 32;
    private final JdbcTemplate jdbcTemplate;

    public VapidKeyStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public VapidKeys loadOrCreate() {
        VapidKeys savedKeys = findSavedKeys();
        if (savedKeys != null) return savedKeys;

        VapidKeys generatedKeys = generateKeys();
        try {
            jdbcTemplate.update(
                    "INSERT INTO app_push_config (id, vapid_public_key, vapid_private_key) VALUES (1, ?, ?)",
                    generatedKeys.publicKey(), generatedKeys.privateKey());
        } catch (DuplicateKeyException exception) {
            savedKeys = findSavedKeys();
            if (savedKeys != null) return savedKeys;
            throw exception;
        }
        return generatedKeys;
    }

    private VapidKeys findSavedKeys() {
        List<VapidKeys> rows = jdbcTemplate.query(
                "SELECT vapid_public_key, vapid_private_key FROM app_push_config WHERE id = 1",
                (resultSet, rowNum) -> new VapidKeys(
                        resultSet.getString("vapid_public_key"),
                        resultSet.getString("vapid_private_key")));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private VapidKeys generateKeys() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            KeyPair pair = generator.generateKeyPair();
            ECPublicKey publicKey = (ECPublicKey) pair.getPublic();
            ECPrivateKey privateKey = (ECPrivateKey) pair.getPrivate();

            byte[] publicPoint = new byte[1 + KEY_BYTES * 2];
            publicPoint[0] = 4;
            copyCoordinate(publicKey.getW().getAffineX(), publicPoint, 1);
            copyCoordinate(publicKey.getW().getAffineY(), publicPoint, 1 + KEY_BYTES);
            byte[] privateScalar = new byte[KEY_BYTES];
            copyCoordinate(privateKey.getS(), privateScalar, 0);

            Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
            return new VapidKeys(encoder.encodeToString(publicPoint), encoder.encodeToString(privateScalar));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Unable to generate a VAPID key pair", exception);
        }
    }

    private void copyCoordinate(BigInteger value, byte[] target, int offset) {
        byte[] source = value.toByteArray();
        int copyLength = Math.min(source.length, KEY_BYTES);
        int sourceOffset = source.length - copyLength;
        System.arraycopy(source, sourceOffset, target, offset + KEY_BYTES - copyLength, copyLength);
    }

    public record VapidKeys(String publicKey, String privateKey) { }
}
