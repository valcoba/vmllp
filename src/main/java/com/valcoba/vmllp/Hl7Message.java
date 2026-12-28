package com.valcoba.vmllp;

import java.io.ByteArrayOutputStream;
import java.util.regex.Pattern;

/** Minimal ER7 (pipe format) reader: only what is needed for transport, acknowledgment and masking. */
final class Hl7Message {

    private static final Pattern SEGMENT_NAME = Pattern.compile("[A-Z][A-Z0-9]{2}");
    private static final String MASK = "***";

    private final String[] segments;
    private final char fieldSeparator;

    Hl7Message(String text) throws MllpException {
        if (text == null || text.length() < 8 || !text.startsWith("MSH")) {
            throw new MllpException("Not an HL7 v2 message: it does not start with an MSH segment");
        }
        segments = text.split("\r\n|\r|\n");
        fieldSeparator = text.charAt(3);
    }

    /** Converts line ends to the segment terminator CR that HL7 requires. */
    static byte[] normalizeSegments(byte[] message) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(message.length + 1);
        for (int i = 0; i < message.length; i++) {
            if (message[i] == '\n') {
                if (i == 0 || message[i - 1] != '\r') {
                    out.write('\r');
                }
            } else {
                out.write(message[i]);
            }
        }
        if (message.length > 0 && message[message.length - 1] != '\r' && message[message.length - 1] != '\n') {
            out.write('\r');
        }
        return out.toByteArray();
    }

    /** MSH-9, e.g. ADT^A01. */
    String messageType() {
        return field("MSH", 9);
    }

    /** MSH-10. */
    String controlId() {
        return field("MSH", 10);
    }

    /** MSA-1. */
    String ackCode() {
        return field("MSA", 1);
    }

    /** MSA-2. */
    String acknowledgedControlId() {
        return field("MSA", 2);
    }

    private String field(String segmentName, int number) {
        for (String segment : segments) {
            if (segment.startsWith(segmentName + fieldSeparator)) {
                String[] parts = split(segment);
                // MSH-1 is the separator itself, so MSH fields are shifted by one.
                int index = "MSH".equals(segmentName) ? number - 1 : number;
                return index < parts.length ? parts[index].trim() : "";
            }
        }
        return "";
    }

    private String[] split(String segment) {
        return segment.split(Pattern.quote(String.valueOf(fieldSeparator)), -1);
    }

    /** Structure of the message with every value replaced, except technical MSH and MSA fields. */
    String masked() {
        StringBuilder out = new StringBuilder();
        for (String segment : segments) {
            String[] parts = split(segment);
            String name = parts[0];
            // Text after a stray line break is not a segment name and may be patient data.
            out.append(SEGMENT_NAME.matcher(name).matches() ? name : MASK);
            for (int i = 1; i < parts.length; i++) {
                out.append(fieldSeparator).append(isTechnical(name, i) ? parts[i] : mask(parts[i]));
            }
            out.append('\n');
        }
        return out.toString();
    }

    private static boolean isTechnical(String segment, int index) {
        if ("MSH".equals(segment)) {
            // MSH-2 encoding characters, 7 timestamp, 9 type, 10 control ID, 11 processing ID, 12 version
            return index == 1 || index == 6 || index >= 8 && index <= 11;
        }
        return "MSA".equals(segment) && index <= 2;
    }

    private static String mask(String value) {
        return value.replaceAll("[^\\^~&]+", "***");
    }
}
