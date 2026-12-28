package com.valcoba.vmllp;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.DefaultEndpoint;

/** Receiver channel configuration. Property names match the attributes in metadata.xml. */
@UriEndpoint(scheme = "vmllp", syntax = "vmllp:address", title = "HL7 v2 MLLP", producerOnly = true)
public class MllpEndpoint extends DefaultEndpoint {

    public enum ProxyType { INTERNET, ON_PREMISE }

    private String host;
    private int port;

    @UriParam
    private ProxyType proxyType = ProxyType.INTERNET;
    @UriParam
    private String locationId;
    @UriParam
    private boolean tls = true;
    @UriParam
    private String clientKeyAlias;
    @UriParam
    private int connectTimeout = 10000;
    @UriParam
    private int responseTimeout = 30000;
    @UriParam
    private MessageFormat messageFormat = MessageFormat.HL7;
    @UriParam
    private Charset charset = StandardCharsets.UTF_8;
    @UriParam
    private boolean validateAck = true;
    @UriParam
    private PayloadLogging payloadLogging = PayloadLogging.OFF;

    private MessageLogSink logSink = new SapMessageLogSink();
    private TlsContextProvider tlsContextProvider = new SapKeystoreTls();

    public MllpEndpoint(String uri, MllpComponent component) {
        super(uri, component);
    }

    final void setAddress(String address) {
        int colon = address == null ? -1 : address.lastIndexOf(':');
        if (colon < 1) {
            throw new IllegalArgumentException("Address must have the form host:port");
        }
        try {
            port = Integer.parseInt(address.substring(colon + 1).trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Address must have the form host:port", e);
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Port must be between 1 and 65535");
        }
        host = address.substring(0, colon).trim();
    }

    @Override
    public Producer createProducer() {
        return new MllpProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) {
        throw new UnsupportedOperationException("vMLLP supports the receiver direction only");
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public String getProxyType() {
        return proxyType.name();
    }

    public void setProxyType(String value) {
        proxyType = ProxyType.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }

    boolean isOnPremise() {
        return proxyType == ProxyType.ON_PREMISE;
    }

    public String getLocationId() {
        return locationId;
    }

    public void setLocationId(String locationId) {
        this.locationId = locationId;
    }

    public boolean isTls() {
        return tls;
    }

    public void setTls(boolean tls) {
        this.tls = tls;
    }

    public String getClientKeyAlias() {
        return clientKeyAlias;
    }

    public void setClientKeyAlias(String clientKeyAlias) {
        this.clientKeyAlias = clientKeyAlias;
    }

    public int getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(int connectTimeout) {
        this.connectTimeout = requirePositive("connectTimeout", connectTimeout);
    }

    public int getResponseTimeout() {
        return responseTimeout;
    }

    public void setResponseTimeout(int responseTimeout) {
        this.responseTimeout = requirePositive("responseTimeout", responseTimeout);
    }

    /** 0 would mean "wait forever" for a socket and block an integration flow. */
    private static int requirePositive(String name, int value) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be greater than 0");
        }
        return value;
    }

    public String getMessageFormat() {
        return messageFormat.name();
    }

    public void setMessageFormat(String value) {
        messageFormat = MessageFormat.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }

    MessageFormat messageFormat() {
        return messageFormat;
    }

    public String getCharset() {
        return charset.name();
    }

    public void setCharset(String name) {
        Charset candidate = Charset.forName(name.trim());
        // MLLP framing and segment handling work on single bytes, which rules out UTF-16/32.
        if (candidate.name().startsWith("UTF-16") || candidate.name().startsWith("UTF-32")) {
            throw new IllegalArgumentException("Charset " + candidate.name() + " cannot be used with MLLP");
        }
        charset = candidate;
    }

    Charset charset() {
        return charset;
    }

    public boolean isValidateAck() {
        return validateAck;
    }

    public void setValidateAck(boolean validateAck) {
        this.validateAck = validateAck;
    }

    public String getPayloadLogging() {
        return payloadLogging.name();
    }

    public void setPayloadLogging(String value) {
        payloadLogging = PayloadLogging.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }

    PayloadLogging payloadLogging() {
        return payloadLogging;
    }

    MessageLogSink logSink() {
        return logSink;
    }

    void useLogSink(MessageLogSink sink) {
        logSink = sink;
    }

    TlsContextProvider tlsContextProvider() {
        return tlsContextProvider;
    }

    void useTlsContextProvider(TlsContextProvider provider) {
        tlsContextProvider = provider;
    }
}
