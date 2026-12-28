package com.valcoba.vmllp;

import javax.net.ssl.SSLContext;

/** Source of keys and trusted certificates; decouples the adapter from the SAP runtime. */
interface TlsContextProvider {
    /** @param keyAlias key pair for client authentication, or empty for none */
    SSLContext create(String keyAlias) throws Exception;
}
