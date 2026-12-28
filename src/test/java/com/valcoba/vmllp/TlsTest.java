package com.valcoba.vmllp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.TrustManagerFactory;

import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Certificates are created for each run; nothing secret is stored in the project. */
class TlsTest {

    private static final char[] PASSWORD = "changeit".toCharArray();
    private static final String MESSAGE = "MSH|^~\\&|SAP|H|KIS|H|20260101120000||ADT^A01|MSG0001|T|2.5\r";
    private static final String ACK = "MSH|^~\\&|KIS|H|SAP|H|20260101120001||ACK|A1|T|2.5\rMSA|AA|MSG0001\r";

    @TempDir
    static Path directory;
    private static KeyStore localhost;
    private static KeyStore otherHost;
    private static KeyStore client;

    private final DefaultCamelContext camel = new DefaultCamelContext();
    private ServerSocket server;

    @BeforeAll
    static void createCertificates() throws Exception {
        localhost = createKeyStore("localhost");
        otherHost = createKeyStore("other.example");
        client = createKeyStore("client.example");
    }

    private static KeyStore createKeyStore(String host) throws Exception {
        File file = directory.resolve(host + ".p12").toFile();
        String keytool = System.getProperty("java.home") + File.separator + "bin" + File.separator + "keytool";
        Process process = new ProcessBuilder(keytool, "-genkeypair", "-alias", "key", "-keyalg", "RSA", "-keysize",
                "2048", "-dname", "CN=" + host, "-ext", "SAN=dns:" + host, "-validity", "2", "-storetype", "PKCS12",
                "-keystore", file.getPath(), "-storepass", new String(PASSWORD)).inheritIO().start();
        assertEquals(0, process.waitFor());
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(file)) {
            store.load(in, PASSWORD);
        }
        return store;
    }

    private static SSLContext context(KeyStore own, KeyStore trusted) throws Exception {
        KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(own, own == null ? null : PASSWORD);
        KeyStore trust = KeyStore.getInstance("PKCS12");
        trust.load(null, null);
        trust.setCertificateEntry("trusted", trusted.getCertificate("key"));
        TrustManagerFactory trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trustManagers.init(trust);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(own == null ? null : keys.getKeyManagers(), trustManagers.getTrustManagers(), null);
        return context;
    }

    @BeforeEach
    void start() {
        camel.start();
    }

    @AfterEach
    void stop() throws Exception {
        camel.stop();
        server.close();
    }

    /** Returns the received message, or null if none arrived. */
    private CompletableFuture<String> serve(KeyStore certificate, boolean clientCertificateRequired) throws Exception {
        server = context(certificate, client).getServerSocketFactory()
                .createServerSocket(0, 5, InetAddress.getLoopbackAddress());
        ((SSLServerSocket) server).setNeedClientAuth(clientCertificateRequired);
        return CompletableFuture.supplyAsync(() -> {
            try (Socket socket = server.accept()) {
                StringBuilder received = new StringBuilder();
                int b;
                while ((b = socket.getInputStream().read()) != MllpClient.END) {
                    if (b < 0) {
                        return null;
                    }
                    received.append((char) b);
                }
                socket.getInputStream().read();
                socket.getOutputStream().write(("\u000B" + ACK + "\u001C\r").getBytes(StandardCharsets.US_ASCII));
                socket.getInputStream().read();
                return received.substring(1);
            } catch (Exception e) {
                return null;
            }
        });
    }

    private Exchange send(TlsContextProvider provider, String options) throws Exception {
        // No tls parameter: encryption has to be the default.
        String uri = "vmllp://localhost:" + server.getLocalPort() + "?responseTimeout=3000" + options;
        camel.getEndpoint(uri, MllpEndpoint.class).useTlsContextProvider(provider);
        Exchange result = camel.createProducerTemplate().request(uri, e -> e.getIn().setBody(MESSAGE));
        if (result.getException() != null) {
            throw result.getException();
        }
        return result;
    }

    @Test
    void sendsEncryptedByDefault() throws Exception {
        CompletableFuture<String> received = serve(localhost, false);
        Exchange result = send(alias -> context(null, localhost), "");
        assertEquals(ACK, result.getMessage().getBody(String.class));
        assertEquals(MESSAGE, received.get(5, TimeUnit.SECONDS));
    }

    @Test
    void rejectsUntrustedCertificate() throws Exception {
        CompletableFuture<String> received = serve(localhost, false);
        MllpException e = assertThrows(MllpException.class, () -> send(alias -> context(null, otherHost), ""));
        assertTrue(e.getMessage().contains("was not sent"));
        assertNull(received.get(5, TimeUnit.SECONDS));
    }

    @Test
    void rejectsCertificateOfAnotherHost() throws Exception {
        CompletableFuture<String> received = serve(otherHost, false);
        assertThrows(MllpException.class, () -> send(alias -> context(null, otherHost), ""));
        assertNull(received.get(5, TimeUnit.SECONDS));
    }

    @Test
    void presentsClientCertificateForAlias() throws Exception {
        CompletableFuture<String> received = serve(localhost, true);
        send(alias -> {
            assertEquals("sap", alias);
            return context(client, localhost);
        }, "&clientKeyAlias=sap");
        assertEquals(MESSAGE, received.get(5, TimeUnit.SECONDS));
    }

    @Test
    void failsWithoutRequiredClientCertificate() throws Exception {
        CompletableFuture<String> received = serve(localhost, true);
        assertThrows(Exception.class, () -> send(alias -> context(null, localhost), ""));
        assertNull(received.get(5, TimeUnit.SECONDS));
    }

    @Test
    void neverFallsBackToPlainText() throws Exception {
        server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        CompletableFuture<Integer> firstByte = CompletableFuture.supplyAsync(() -> {
            try (Socket socket = server.accept()) {
                int b = socket.getInputStream().read();
                socket.getOutputStream().write("no tls\r\n".getBytes(StandardCharsets.US_ASCII));
                return b;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        assertThrows(MllpException.class, () -> send(alias -> context(null, localhost), ""));
        assertEquals(0x16, firstByte.get(5, TimeUnit.SECONDS)); // TLS handshake record
    }

    @Test
    void missingSapKeystoreFailsClearly() throws Exception {
        serve(localhost, false);
        MllpException e = assertThrows(MllpException.class, () -> send(new SapKeystoreTls(), ""));
        assertTrue(e.getMessage().contains("keystore"));
    }
}
