package com.valcoba.vmllp;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.concurrent.TimeUnit;

/** MLLP framing: {@code <VT> message <FS><CR>}. */
final class MllpClient {

    static final byte START = 0x0B;
    static final byte END = 0x1C;
    static final byte CR = 0x0D;
    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    private static final int TRAILING_CR_TIMEOUT_MILLIS = 200;

    private MllpClient() {
    }

    static byte[] exchange(Socket socket, byte[] message, int timeoutMillis) throws IOException {
        for (byte b : message) {
            if (b == START || b == END) {
                throw new MllpException("The message contains MLLP control characters (0x0B or 0x1C)");
            }
        }
        byte[] frame = new byte[message.length + 3];
        frame[0] = START;
        System.arraycopy(message, 0, frame, 1, message.length);
        frame[frame.length - 2] = END;
        frame[frame.length - 1] = CR;
        try {
            OutputStream out = socket.getOutputStream();
            out.write(frame);
            out.flush();
            return readFrame(socket, timeoutMillis);
        } catch (SocketTimeoutException e) {
            throw new MllpException("No complete acknowledgment within " + timeoutMillis
                    + " ms. The receiver may have processed the message; check before sending it again", e);
        }
    }

    private static byte[] readFrame(Socket socket, int timeoutMillis) throws IOException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        InputStream in = socket.getInputStream();
        while (read(socket, in, deadline) != START) {
            // Skip anything before the start block, for example the CR of a previous frame.
        }
        ByteArrayOutputStream response = new ByteArrayOutputStream();
        int b;
        while ((b = read(socket, in, deadline)) != END) {
            if (response.size() == MAX_RESPONSE_BYTES) {
                throw new MllpException("The acknowledgment is larger than " + MAX_RESPONSE_BYTES + " bytes");
            }
            response.write(b);
        }
        skipTrailingCr(socket, in);
        return response.toByteArray();
    }

    /**
     * Closing a socket with unread data resets the connection, which the receiver would report as an error.
     * The acknowledgment is already complete here, so a receiver that omits the CR is tolerated.
     */
    private static void skipTrailingCr(Socket socket, InputStream in) {
        try {
            socket.setSoTimeout(TRAILING_CR_TIMEOUT_MILLIS);
            in.read();
        } catch (IOException e) {
            // Nothing to skip.
        }
    }

    /** Applies the timeout to the whole response, so a slowly dripping peer cannot block the flow. */
    private static int read(Socket socket, InputStream in, long deadline) throws IOException {
        long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
        if (remaining <= 0) {
            throw new SocketTimeoutException("Response timeout");
        }
        socket.setSoTimeout((int) remaining);
        int b = in.read();
        if (b < 0) {
            throw new MllpException("The receiver closed the connection before the acknowledgment was complete."
                    + " It may have processed the message; check before sending it again");
        }
        return b;
    }
}
