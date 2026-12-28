package com.valcoba.vmllp;

import java.io.IOException;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;

/** Adds TLS to an open connection, direct or through the Cloud Connector. */
final class TlsConnector {

    private TlsConnector() {
    }

    /** Takes ownership of the plain socket and closes it if the handshake fails. */
    static Socket secure(Socket plain, String host, int port, TlsContextProvider provider, String keyAlias,
            int timeout) throws IOException {
        try {
            SSLContext context;
            try {
                context = provider.create(keyAlias);
            } catch (Exception e) {
                throw new MllpException("Keys and certificates could not be read from the keystore", e);
            }
            SSLSocket socket = (SSLSocket) context.getSocketFactory().createSocket(plain, host, port, true);
            List<String> protocols = new ArrayList<>(Arrays.asList("TLSv1.3", "TLSv1.2"));
            protocols.retainAll(Arrays.asList(socket.getSupportedProtocols()));
            socket.setEnabledProtocols(protocols.toArray(new String[0]));
            SSLParameters parameters = socket.getSSLParameters();
            // Plain SSL sockets do not compare the host name with the certificate unless told to.
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            socket.setSSLParameters(parameters);
            socket.setSoTimeout(timeout);
            try {
                socket.startHandshake();
            } catch (IOException e) {
                throw new MllpException("TLS handshake with " + host + ":" + port + " failed; the message was not"
                        + " sent. Check that the receiver supports TLS 1.2 or higher, that its certificate is trusted"
                        + " in the keystore and that it is issued for this host name", e);
            }
            return socket;
        } catch (IOException | RuntimeException e) {
            plain.close();
            throw e;
        }
    }
}
