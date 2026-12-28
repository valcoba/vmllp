package com.valcoba.vmllp;

import java.io.IOException;

/**
 * Transport or acknowledgment failure. Messages end up in logs and alerts, so they must never contain
 * HL7 field content other than the acknowledgment code and the message control ID.
 */
public class MllpException extends IOException {
    private static final long serialVersionUID = 1L;

    public MllpException(String message) {
        super(message);
    }

    public MllpException(String message, Throwable cause) {
        super(message, cause);
    }
}
