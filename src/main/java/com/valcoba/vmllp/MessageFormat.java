package com.valcoba.vmllp;

/** Format of the message body in the integration flow; the receiver always gets ER7. */
public enum MessageFormat {
    /** ER7, the pipe format; passed through unchanged. */
    HL7,
    /** XML as described in docs/xml-format.md, for the request and the acknowledgment. */
    XML
}
