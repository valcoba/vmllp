package com.valcoba.vmllp;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import com.sap.it.api.ITApiFactory;
import com.sap.it.api.ccs.adapter.CloudConnectorContext;
import com.sap.it.api.ccs.adapter.CloudConnectorProperties;
import com.sap.it.api.ccs.adapter.ConnectionType;
import com.sap.it.api.ccs.adapter.enums.AuthType;

/** Opens TCP connections through the SAP Cloud Connector (SOCKS5 with SAP's JWT authentication method). */
final class CloudConnectorSocks5 {

    private static final int VERSION = 0x05;
    private static final int METHOD_JWT = 0x80;

    private CloudConnectorSocks5() {
    }

    static Socket open(String host, int port, String locationId, int timeout) throws IOException {
        String proxyHost;
        int proxyPort;
        String token;
        try {
            CloudConnectorContext context = new CloudConnectorContext();
            context.setConnectionType(ConnectionType.TCP);
            CloudConnectorProperties properties = ITApiFactory.getService(CloudConnectorProperties.class, context);
            if (properties == null) {
                throw new MllpException("The Cloud Connector service is not available in this runtime");
            }
            if (properties.getAuthType() != AuthType.JWTTokenAuthentication) {
                throw new MllpException("Only JWT authentication to the Cloud Connector is supported"
                        + " (Cloud Foundry environment)");
            }
            proxyHost = properties.getProxyHost();
            proxyPort = properties.getProxyPort();
            token = properties.getJWTToken();
        } catch (MllpException e) {
            throw e;
        } catch (Exception e) {
            throw new MllpException("Cloud Connector connection data could not be read", e);
        }
        return open(new InetSocketAddress(proxyHost, proxyPort), token, host, port, locationId, timeout);
    }

    static Socket open(InetSocketAddress proxy, String token, String host, int port, String locationId, int timeout)
            throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(proxy, timeout);
            socket.setSoTimeout(timeout);
            handshake(socket, token, host, port, locationId);
            return socket;
        } catch (IOException | RuntimeException e) {
            socket.close();
            throw e;
        }
    }

    private static void handshake(Socket socket, String token, String host, int port, String locationId)
            throws IOException {
        DataInputStream in = new DataInputStream(socket.getInputStream());
        OutputBuffer out = new OutputBuffer(socket);

        out.data.write(new byte[] {VERSION, 1, (byte) METHOD_JWT});
        out.send();
        if (in.readUnsignedByte() != VERSION || in.readUnsignedByte() != METHOD_JWT) {
            throw new MllpException("The Cloud Connector proxy does not accept JWT authentication");
        }

        byte[] jwt = token.getBytes(StandardCharsets.US_ASCII);
        byte[] location = locationId == null || locationId.trim().isEmpty() ? new byte[0]
                : Base64.getEncoder().encode(locationId.trim().getBytes(StandardCharsets.UTF_8));
        requireOneByteLength("Location ID", location);
        out.data.writeByte(1);
        out.data.writeInt(jwt.length);
        out.data.write(jwt);
        out.data.writeByte(location.length);
        out.data.write(location);
        out.send();
        in.readUnsignedByte();
        int status = in.readUnsignedByte();
        if (status != 0) {
            throw new MllpException("Cloud Connector authentication failed (status " + status
                    + "). Check the location ID and whether the Cloud Connector is connected");
        }

        byte[] target = host.getBytes(StandardCharsets.US_ASCII);
        requireOneByteLength("Host name", target);
        out.data.write(new byte[] {VERSION, 1, 0, 3});
        out.data.writeByte(target.length);
        out.data.write(target);
        out.data.writeShort(port);
        out.send();
        in.readUnsignedByte();
        int reply = in.readUnsignedByte();
        if (reply != 0) {
            throw new MllpException("The Cloud Connector refused the connection (SOCKS5 reply " + reply
                    + "). Check that the virtual host and port are exposed as a TCP system");
        }
        in.readUnsignedByte();
        int addressType = in.readUnsignedByte();
        int addressLength = addressType == 1 ? 4 : addressType == 4 ? 16 : in.readUnsignedByte();
        in.readFully(new byte[addressLength + 2]);
    }

    private static void requireOneByteLength(String name, byte[] value) throws MllpException {
        if (value.length > 255) {
            throw new MllpException(name + " is too long");
        }
    }

    /** Collects a protocol step so that it leaves in one write. */
    private static final class OutputBuffer {
        private final Socket socket;
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final DataOutputStream data = new DataOutputStream(bytes);

        OutputBuffer(Socket socket) {
            this.socket = socket;
        }

        void send() throws IOException {
            bytes.writeTo(socket.getOutputStream());
            socket.getOutputStream().flush();
            bytes.reset();
        }
    }
}
