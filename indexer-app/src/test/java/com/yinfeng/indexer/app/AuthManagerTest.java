package com.yinfeng.indexer.app;

import com.yinfeng.indexer.app.config.IndexerProperties;
import com.yinfeng.indexer.app.security.AuthManager;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 鉴权 Token 签发、验签与篡改拦截单元测试。
 * Unit tests for HMAC-SHA256 bearer token issuance, verification, and tamper rejection.
 */
class AuthManagerTest {
    @Test
    void issuesAndVerifiesHmacTokenAndRejectsTampering() {
        IndexerProperties props = new IndexerProperties();
        props.getAuth().setUsername("admin");
        props.getAuth().setPassword("secret");
        props.getAuth().setSecret("test-signing-key");
        AuthManager mgr = new AuthManager(props);

        assertTrue(mgr.authenticate("admin", "secret"));
        assertFalse(mgr.authenticate("admin", "wrong"));

        AuthManager.IssuedToken tok = mgr.issue("admin");
        assertEquals("admin", mgr.verify(tok.token()).orElse(""));
        assertTrue(mgr.verify(tok.token() + "x").isEmpty());
        assertTrue(mgr.verify("malformed").isEmpty());
    }
}
