package com.mugen.web.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.security.converter.RsaKeyConverters;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.interfaces.RSAPublicKey;

/** Reads mugen-auth's RS256 public key, the one every verifier — servlet or reactive — loads at startup. */
@Slf4j
public final class PemKeys {

    private PemKeys() {
    }

    /** X.509 PEM. Fails startup, not the first request, when the file is missing or malformed. */
    public static RSAPublicKey publicKey(Resource pem) {
        try (InputStream in = pem.getInputStream()) {
            RSAPublicKey key = RsaKeyConverters.x509().convert(in);
            log.info("Loaded RS256 verification key from {}", pem.getDescription());
            return key;
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot read the verification key " + pem.getDescription(), ex);
        }
    }
}
