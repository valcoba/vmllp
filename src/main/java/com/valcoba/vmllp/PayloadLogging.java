package com.valcoba.vmllp;

/** What the adapter writes to the message processing log. */
public enum PayloadLogging {
    /** Nothing. */
    OFF,
    /** Message type, control ID, size, duration and acknowledgment code. */
    METADATA,
    /** METADATA plus the message structure with all field values masked. */
    MASKED,
    /** METADATA plus the complete messages, including patient data. */
    FULL
}
