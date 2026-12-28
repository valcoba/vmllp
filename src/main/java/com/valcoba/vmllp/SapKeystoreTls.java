package com.valcoba.vmllp;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;

import com.sap.it.api.ITApiFactory;
import com.sap.it.api.keystore.KeystoreService;

/** Uses the keystore of the tenant. Read for every connection, so renewed certificates apply at once. */
class SapKeystoreTls implements TlsContextProvider {

    @Override
    public SSLContext create(String keyAlias) throws Exception {
        KeystoreService keystore = ITApiFactory.getService(KeystoreService.class, null);
        if (keystore == null) {
            throw new IllegalStateException("Keystore service is not available");
        }
        // Without an alias no client certificate is offered, instead of letting the runtime pick one.
        KeyManager[] keys = keyAlias.isEmpty() ? null : keystore.getKeyManagers(keyAlias);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(keys, keystore.getTrustManagers(), null);
        return context;
    }
}
