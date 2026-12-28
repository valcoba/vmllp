package com.valcoba.vmllp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

/** All messages are synthetic. */
class MllpAdapterTest {

    private static final String ADT = "MSH|^~\\&|SAP|HOSPITAL|KIS|HOSPITAL|20260101120000||ADT^A01|MSG0001|T|2.5\r"
            + "PID|1||4711^^^HOSPITAL^PI||Müster^Erika||19700101|F\r";

    private final DefaultCamelContext camel = new DefaultCamelContext();
    private final Map<String, String> loggedAttributes = new LinkedHashMap<>();
    private final Map<String, String> loggedAttachments = new LinkedHashMap<>();
    private ServerSocket server;

    @BeforeEach
    void start() throws Exception {
        server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        camel.start();
    }

    @AfterEach
    void stop() throws Exception {
        camel.stop();
        server.close();
    }

    private static String ack(String code, String controlId) {
        return "MSH|^~\\&|KIS|HOSPITAL|SAP|HOSPITAL|20260101120001||ACK^A01|ACK1|T|2.5\rMSA|" + code + "|" + controlId
                + "|Patient Erika unknown\r";
    }

    private static byte[] readFrame(InputStream in) throws Exception {
        assertEquals(0x0B, in.read());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != 0x1C) {
            out.write(b);
        }
        assertEquals(0x0D, in.read());
        return out.toByteArray();
    }

    /** Accepts one connection, answers with the given bytes and returns what was received. */
    private CompletableFuture<byte[]> respond(byte[] reply) {
        return CompletableFuture.supplyAsync(() -> {
            try (Socket socket = server.accept()) {
                byte[] received = readFrame(socket.getInputStream());
                socket.getOutputStream().write(reply);
                socket.getOutputStream().flush();
                socket.getInputStream().read();
                return received;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static byte[] frame(String text) {
        return ("\u000B" + text + "\u001C\r").getBytes(StandardCharsets.UTF_8);
    }

    private Exchange send(Object body, String options) throws Exception {
        String uri = "vmllp://localhost:" + server.getLocalPort() + "?tls=false&responseTimeout=2000" + options;
        camel.getEndpoint(uri, MllpEndpoint.class).useLogSink((exchange, attributes, attachments) -> {
            loggedAttributes.putAll(attributes);
            loggedAttachments.putAll(attachments);
        });
        Exchange result = camel.createProducerTemplate().request(uri, exchange -> exchange.getIn().setBody(body));
        if (result.getException() != null) {
            throw result.getException();
        }
        return result;
    }

    @Test
    void sendsMessageAndReturnsAck() throws Exception {
        CompletableFuture<byte[]> received = respond(frame(ack("AA", "MSG0001")));
        Exchange result = send(ADT, "");
        assertEquals(ack("AA", "MSG0001"), result.getMessage().getBody(String.class));
        assertEquals("AA", result.getMessage().getHeader(MllpProducer.HEADER_ACK_CODE));
        assertEquals("MSG0001", result.getMessage().getHeader(MllpProducer.HEADER_CONTROL_ID));
        assertArrayEquals(ADT.getBytes(StandardCharsets.UTF_8), received.get(5, TimeUnit.SECONDS));
    }

    @Test
    void convertsLineEndsAndCharset() throws Exception {
        CompletableFuture<byte[]> received = respond(frame(ack("AA", "MSG0001")));
        send(ADT.replace("\r", "\r\n").trim(), "&charset=ISO-8859-1");
        assertEquals(ADT, new String(received.get(5, TimeUnit.SECONDS), Charset.forName("ISO-8859-1")));
    }

    @Test
    void convertsXmlRequestAndAck() throws Exception {
        CompletableFuture<byte[]> received = respond(frame(ack("AA", "MSG0001")));
        Exchange result = send(Hl7Xml.toXml(ADT), "&messageFormat=XML&payloadLogging=MASKED");
        assertEquals(ADT, new String(received.get(5, TimeUnit.SECONDS), StandardCharsets.UTF_8));
        assertEquals(Hl7Xml.toXml(ack("AA", "MSG0001")), result.getMessage().getBody(String.class));
        assertEquals("AA", result.getMessage().getHeader(MllpProducer.HEADER_ACK_CODE));
        assertTrue(loggedAttachments.get("HL7 request (masked)").contains("PID|***||"));
    }

    @Test
    void readsBinaryXmlInItsOwnEncoding() throws Exception {
        CompletableFuture<byte[]> received = respond(frame(ack("AA", "MSG0001")));
        String xml = Hl7Xml.toXml(ADT).replace("UTF-8", "ISO-8859-1");
        send(xml.getBytes(StandardCharsets.ISO_8859_1), "&messageFormat=XML");
        assertEquals(ADT, new String(received.get(5, TimeUnit.SECONDS), StandardCharsets.UTF_8));
    }

    @Test
    void xmlWithCharactersOutsideTheCharsetIsNotSent() {
        String xml = Hl7Xml.toXml(ADT.replace("Müster", "Wałęsa"));
        MllpException e = assertThrows(MllpException.class,
                () -> send(xml, "&messageFormat=XML&charset=ISO-8859-1"));
        assertTrue(e.getMessage().contains("ISO-8859-1"));
        assertFalse(e.getMessage().contains("Wa"));
    }

    @Test
    void unreadableAckIsReturnedAsXmlWhenValidationIsOff() throws Exception {
        respond(frame("busy < 5\u0001"));
        String body = send(Hl7Xml.toXml(ADT), "&messageFormat=XML&validateAck=false").getMessage()
                .getBody(String.class);
        assertTrue(body.contains("<UnparsedLine>busy &lt; 5\uFFFD</UnparsedLine>"), body);
    }

    @RepeatedTest(100)
    void closesConnectionCleanly() throws Exception {
        CompletableFuture<byte[]> received = respond(frame(ack("AA", "MSG0001")));
        send(ADT, "");
        // Fails with "Connection reset" if the adapter leaves data unread.
        received.get(5, TimeUnit.SECONDS);
    }

    @Test
    void acceptsAckWithoutTrailingCr() throws Exception {
        respond(("\u000B" + ack("AA", "MSG0001") + "\u001C").getBytes(StandardCharsets.UTF_8));
        assertEquals("AA", send(ADT, "").getMessage().getHeader(MllpProducer.HEADER_ACK_CODE));
    }

    @Test
    void negativeAckFailsWithoutLeakingContent() {
        respond(frame(ack("AE", "MSG0001")));
        MllpException e = assertThrows(MllpException.class, () -> send(ADT, ""));
        assertTrue(e.getMessage().contains("'AE'"));
        assertFalse(e.getMessage().contains("Erika"));
    }

    @Test
    void negativeAckIsReturnedWhenValidationIsOff() throws Exception {
        respond(frame(ack("AE", "MSG0001")));
        assertEquals("AE", send(ADT, "&validateAck=false").getMessage().getHeader(MllpProducer.HEADER_ACK_CODE));
    }

    @Test
    void ackForAnotherMessageFails() {
        respond(frame(ack("AA", "OTHER")));
        assertThrows(MllpException.class, () -> send(ADT, ""));
    }

    @Test
    void missingAckTimesOut() {
        respond(new byte[0]);
        MllpException e = assertThrows(MllpException.class, () -> send(ADT, ""));
        assertTrue(e.getMessage().contains("check before sending it again"));
    }

    @Test
    void rejectsInvalidInputBeforeConnecting() {
        assertThrows(MllpException.class, () -> send("no hl7 content", ""));
        assertThrows(MllpException.class, () -> send(ADT.replace("MSG0001", ""), ""));
    }

    @Test
    void logsNothingByDefault() throws Exception {
        respond(frame(ack("AA", "MSG0001")));
        send(ADT, "");
        assertTrue(loggedAttributes.isEmpty());
        assertTrue(loggedAttachments.isEmpty());
    }

    @Test
    void metadataLoggingHasNoContent() throws Exception {
        respond(frame(ack("AA", "MSG0001")));
        send(ADT, "&payloadLogging=METADATA");
        assertEquals("ADT^A01", loggedAttributes.get("HL7 Message Type"));
        assertTrue(loggedAttachments.isEmpty());
        assertFalse(loggedAttributes.toString().contains("4711"));
    }

    @Test
    void maskedLoggingHidesPatientDataAlsoOnFailure() {
        respond(frame(ack("AE", "MSG0001")));
        assertThrows(MllpException.class, () -> send(ADT + "Erika stray text\r", "&payloadLogging=MASKED"));
        String log = loggedAttachments.toString();
        assertTrue(log.contains("PID|***||***^^^***^***||***^***||***|***"), log);
        assertTrue(log.contains("MSA|AE|MSG0001|***"), log);
        for (String secret : new String[] {"Erika", "Müster", "4711", "19700101"}) {
            assertFalse(log.contains(secret), secret);
        }
    }

    @Test
    void fullLoggingContainsMessage() throws Exception {
        respond(frame(ack("AA", "MSG0001")));
        send(ADT, "&payloadLogging=FULL");
        assertEquals(ADT, loggedAttachments.get("HL7 request"));
    }

    @Test
    void unavailableSapLogDoesNotFailDelivery() throws Exception {
        respond(frame(ack("AA", "MSG0001")));
        String uri = "vmllp://localhost:" + server.getLocalPort() + "?tls=false&payloadLogging=METADATA";
        assertEquals(ack("AA", "MSG0001"), camel.createProducerTemplate().requestBody(uri, ADT, String.class));
    }

    @Test
    void onPremiseWithoutSapRuntimeFailsClearly() {
        String uri = "vmllp://kis:2575?proxyType=ON_PREMISE&locationId=";
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> camel.createProducerTemplate().requestBody(uri, ADT));
        assertTrue(e.getCause().getMessage().contains("Cloud Connector"), e.getCause().toString());
    }

    @Test
    void opensCloudConnectorTunnel() throws Exception {
        CompletableFuture<String> proxy = CompletableFuture.supplyAsync(() -> {
            try (Socket socket = server.accept()) {
                DataInputStream in = new DataInputStream(socket.getInputStream());
                byte[] greeting = new byte[3];
                in.readFully(greeting);
                assertArrayEquals(new byte[] {5, 1, (byte) 0x80}, greeting);
                socket.getOutputStream().write(new byte[] {5, (byte) 0x80});
                assertEquals(1, in.readByte());
                byte[] jwt = new byte[in.readInt()];
                in.readFully(jwt);
                byte[] location = new byte[in.readUnsignedByte()];
                in.readFully(location);
                socket.getOutputStream().write(new byte[] {1, 0});
                byte[] connect = new byte[4];
                in.readFully(connect);
                assertArrayEquals(new byte[] {5, 1, 0, 3}, connect);
                byte[] host = new byte[in.readUnsignedByte()];
                in.readFully(host);
                int port = in.readUnsignedShort();
                socket.getOutputStream().write(new byte[] {5, 0, 0, 1, 0, 0, 0, 0, 0, 0});
                readFrame(in);
                socket.getOutputStream().write(frame(ack("AA", "MSG0001")));
                return new String(jwt) + "/" + new String(Base64.getDecoder().decode(location)) + "/"
                        + new String(host) + ":" + port;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        InetSocketAddress address = new InetSocketAddress(server.getInetAddress(), server.getLocalPort());
        try (Socket socket = CloudConnectorSocks5.open(address, "token", "kis.virtual", 2575, "clinic", 2000)) {
            byte[] reply = MllpClient.exchange(socket, ADT.getBytes(StandardCharsets.UTF_8), 2000);
            assertEquals(ack("AA", "MSG0001"), new String(reply, StandardCharsets.UTF_8));
        }
        assertEquals("token/clinic/kis.virtual:2575", proxy.get(5, TimeUnit.SECONDS));
    }
}
