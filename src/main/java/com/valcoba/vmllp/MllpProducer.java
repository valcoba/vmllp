package com.valcoba.vmllp;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.support.DefaultProducer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Sends one HL7 v2 message per exchange and returns the acknowledgment as the new message body. */
public class MllpProducer extends DefaultProducer {

    public static final String HEADER_CONTROL_ID = "Hl7MessageControlId";
    public static final String HEADER_ACK_CODE = "Hl7AckCode";

    private static final Logger LOG = LoggerFactory.getLogger(MllpProducer.class);

    private final MllpEndpoint endpoint;

    public MllpProducer(MllpEndpoint endpoint) {
        super(endpoint);
        this.endpoint = endpoint;
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        boolean xml = endpoint.messageFormat() == MessageFormat.XML;
        byte[] request = xml ? readXmlBody(exchange.getIn())
                : Hl7Message.normalizeSegments(readBody(exchange.getIn()));
        String requestText = new String(request, endpoint.charset());
        Hl7Message message = new Hl7Message(requestText);
        if (endpoint.isValidateAck() && message.controlId().isEmpty()) {
            throw new MllpException("MSH-10 (message control ID) is empty, so the acknowledgment cannot be checked");
        }

        long start = System.nanoTime();
        String responseText = null;
        Hl7Message ack = null;
        try {
            byte[] response;
            try (Socket socket = connect()) {
                response = MllpClient.exchange(socket, request, endpoint.getResponseTimeout());
            }
            responseText = new String(response, endpoint.charset());
            if (endpoint.isValidateAck()) {
                ack = new Hl7Message(responseText);
                checkAck(message, ack);
            } else if (responseText.startsWith("MSH") && responseText.length() >= 8) {
                ack = new Hl7Message(responseText);
            }
        } finally {
            log(exchange, message, requestText, request.length, ack, responseText, System.nanoTime() - start);
        }

        Message result = exchange.getMessage();
        result.setBody(xml ? Hl7Xml.toXml(responseText) : responseText);
        result.setHeader(HEADER_CONTROL_ID, message.controlId());
        result.setHeader(HEADER_ACK_CODE, ack == null ? "" : ack.ackCode());
    }

    /** Text is encoded with the configured charset; binary content is sent as it is. */
    private byte[] readBody(Message in) throws MllpException {
        Object body = in.getBody();
        if (body instanceof String) {
            return ((String) body).getBytes(endpoint.charset());
        }
        byte[] bytes = in.getBody(byte[].class);
        if (bytes == null) {
            throw new MllpException("The message body is empty");
        }
        return bytes;
    }

    private byte[] readXmlBody(Message in) throws MllpException {
        Object body = in.getBody();
        String er7;
        if (body instanceof String) {
            er7 = Hl7Xml.toEr7((String) body);
        } else {
            // The parser detects the encoding of binary XML; the configured charset is that of the receiver.
            er7 = Hl7Xml.toEr7(readBody(in));
        }
        try {
            ByteBuffer encoded = endpoint.charset().newEncoder().encode(CharBuffer.wrap(er7));
            byte[] bytes = new byte[encoded.remaining()];
            encoded.get(bytes);
            return bytes;
        } catch (CharacterCodingException e) {
            throw new MllpException("The message contains characters that do not exist in the character set "
                    + endpoint.getCharset());
        }
    }

    private Socket connect() throws IOException {
        Socket socket = connectPlain();
        if (!endpoint.isTls()) {
            return socket;
        }
        String keyAlias = endpoint.getClientKeyAlias() == null ? "" : endpoint.getClientKeyAlias().trim();
        return TlsConnector.secure(socket, endpoint.getHost(), endpoint.getPort(), endpoint.tlsContextProvider(),
                keyAlias, endpoint.getConnectTimeout());
    }

    private Socket connectPlain() throws IOException {
        if (endpoint.isOnPremise()) {
            return CloudConnectorSocks5.open(endpoint.getHost(), endpoint.getPort(), endpoint.getLocationId(),
                    endpoint.getConnectTimeout());
        }
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(endpoint.getHost(), endpoint.getPort()),
                    endpoint.getConnectTimeout());
            return socket;
        } catch (IOException e) {
            socket.close();
            throw e;
        }
    }

    private static void checkAck(Hl7Message message, Hl7Message ack) throws MllpException {
        String code = ack.ackCode();
        if (!message.controlId().equals(ack.acknowledgedControlId())) {
            throw new MllpException("The acknowledgment does not belong to message " + message.controlId());
        }
        if (!"AA".equals(code) && !"CA".equals(code)) {
            // MSA-3 and ERR may quote patient data and are therefore left out.
            throw new MllpException("The receiver rejected message " + message.controlId()
                    + " with acknowledgment code '" + code + "'");
        }
    }

    private void log(Exchange exchange, Hl7Message message, String request, int size, Hl7Message ack,
            String response, long nanos) {
        PayloadLogging mode = endpoint.payloadLogging();
        if (mode == PayloadLogging.OFF) {
            return;
        }
        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("HL7 Message Type", message.messageType());
        attributes.put("HL7 Control ID", message.controlId());
        attributes.put("HL7 Ack Code", ack == null ? "none" : ack.ackCode());
        attributes.put("Request Bytes", String.valueOf(size));
        attributes.put("Duration ms", String.valueOf(TimeUnit.NANOSECONDS.toMillis(nanos)));

        Map<String, String> attachments = new LinkedHashMap<>();
        if (mode == PayloadLogging.MASKED) {
            attachments.put("HL7 request (masked)", message.masked());
            if (ack != null) {
                attachments.put("HL7 acknowledgment (masked)", ack.masked());
            }
        } else if (mode == PayloadLogging.FULL) {
            attachments.put("HL7 request", request);
            if (response != null) {
                attachments.put("HL7 acknowledgment", response);
            }
        }
        try {
            endpoint.logSink().write(exchange, attributes, attachments);
        } catch (Exception | LinkageError e) {
            // Logging must never turn a delivered message into a failed one.
            LOG.warn("Message log entry could not be written: {}", e.getClass().getName());
        }
    }
}
