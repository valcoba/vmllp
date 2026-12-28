package com.valcoba.vmllp;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/** Converts between ER7 and the generic XML format described in docs/xml-format.md. */
final class Hl7Xml {

    private static final String ROOT = "HL7Message";
    private static final String UNPARSED = "UnparsedLine";
    private static final String ESCAPE = "escape";
    private static final Pattern SEGMENT_NAME = Pattern.compile("[A-Z][A-Z0-9]{2}");
    private static final Pattern POSITION = Pattern.compile("[1-9][0-9]{0,2}");
    /** Root, segment, field, component, subcomponent, escape. */
    private static final int MAX_DEPTH = 6;

    private Hl7Xml() {
    }

    // ---- ER7 to XML ----

    /** Never fails: it is used for acknowledgments, when the message has already been delivered. */
    static String toXml(String er7) {
        Delimiters delimiters = Delimiters.of(er7);
        StringBuilder out = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<" + ROOT + ">\n");
        for (String line : er7.split("\r\n|\r|\n")) {
            if (line.trim().isEmpty()) {
                continue;
            }
            String[] fields = split(line, delimiters.field);
            String name = fields[0];
            if (!SEGMENT_NAME.matcher(name).matches()) {
                out.append("  <").append(UNPARSED).append('>');
                appendEscaped(out, line);
                out.append("</").append(UNPARSED).append(">\n");
                continue;
            }
            out.append("  <").append(name).append(">\n");
            boolean header = "MSH".equals(name);
            if (header) {
                appendRaw(out, "MSH.1", String.valueOf(delimiters.field));
                appendRaw(out, "MSH.2", fields.length > 1 ? fields[1] : "");
            }
            // MSH-1 is the separator itself, so MSH fields are shifted by one.
            for (int i = header ? 2 : 1; i < fields.length; i++) {
                appendField(out, name + "." + (header ? i + 1 : i), fields[i], delimiters);
            }
            out.append("  </").append(name).append(">\n");
        }
        return out.append("</").append(ROOT).append(">\n").toString();
    }

    private static void appendRaw(StringBuilder out, String name, String value) {
        out.append("    <").append(name).append('>');
        appendEscaped(out, value);
        out.append("</").append(name).append(">\n");
    }

    private static void appendField(StringBuilder out, String name, String field, Delimiters delimiters) {
        String[] repetitions = split(field, delimiters.repetition);
        for (String repetition : repetitions) {
            StringBuilder content = new StringBuilder();
            String[] components = split(repetition, delimiters.component);
            for (int c = 0; c < components.length; c++) {
                appendComponent(content, name + "." + (c + 1), components[c], delimiters);
            }
            // An empty repetition is kept, because it holds the place of a value.
            if (content.length() > 0 || repetitions.length > 1) {
                out.append("    <").append(name).append('>').append(content).append("</").append(name).append(">\n");
            }
        }
    }

    private static void appendComponent(StringBuilder out, String name, String component, Delimiters delimiters) {
        String[] parts = split(component, delimiters.subcomponent);
        StringBuilder content = new StringBuilder();
        if (parts.length == 1) {
            appendValue(content, component, delimiters);
        } else {
            for (int s = 0; s < parts.length; s++) {
                if (!parts[s].isEmpty()) {
                    content.append('<').append(name).append('.').append(s + 1).append('>');
                    appendValue(content, parts[s], delimiters);
                    content.append("</").append(name).append('.').append(s + 1).append('>');
                }
            }
        }
        if (content.length() > 0) {
            out.append('<').append(name).append('>').append(content).append("</").append(name).append('>');
        }
    }

    private static void appendValue(StringBuilder out, String value, Delimiters delimiters) {
        int position = 0;
        while (position < value.length()) {
            int start = delimiters.escape == 0 ? -1 : value.indexOf(delimiters.escape, position);
            int end = start < 0 ? -1 : value.indexOf(delimiters.escape, start + 1);
            if (end <= start + 1) {
                // No complete escape sequence from here on.
                int next = end < 0 ? value.length() : end;
                appendEscaped(out, value.substring(position, next));
                position = next;
                if (end < 0) {
                    return;
                }
                continue;
            }
            appendEscaped(out, value.substring(position, start));
            String code = value.substring(start + 1, end);
            char decoded = code.length() == 1 ? delimiters.decode(code.charAt(0)) : 0;
            if (decoded != 0) {
                appendEscaped(out, String.valueOf(decoded));
            } else {
                out.append('<').append(ESCAPE).append(" V=\"");
                appendEscaped(out, code);
                out.append("\"/>");
            }
            position = end + 1;
        }
    }

    private static void appendEscaped(StringBuilder out, String text) {
        for (int i = 0; i < text.length();) {
            int c = text.codePointAt(i);
            i += Character.charCount(c);
            switch (c) {
                case '&': out.append("&amp;"); break;
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                case '"': out.append("&quot;"); break;
                default:
                    boolean allowed = c == '\t' || c >= 0x20 && c <= 0xD7FF || c >= 0xE000 && c <= 0xFFFD
                            || c >= 0x10000;
                    out.appendCodePoint(allowed ? c : 0xFFFD);
            }
        }
    }

    private static String[] split(String text, char delimiter) {
        return delimiter == 0 ? new String[] {text} : text.split(Pattern.quote(String.valueOf(delimiter)), -1);
    }

    // ---- XML to ER7 ----

    static String toEr7(String xml) throws MllpException {
        String text = xml.startsWith("\uFEFF") ? xml.substring(1) : xml;
        return toEr7(factory -> factory.createXMLStreamReader(new StringReader(text)));
    }

    static String toEr7(byte[] xml) throws MllpException {
        return toEr7(factory -> factory.createXMLStreamReader(new ByteArrayInputStream(xml)));
    }

    private interface Source {
        XMLStreamReader open(XMLInputFactory factory) throws XMLStreamException;
    }

    private static String toEr7(Source source) throws MllpException {
        Node root = parse(source);
        if (!ROOT.equals(root.name)) {
            throw invalid("the root element must be " + ROOT);
        }
        List<Node> segments = root.elementsOnly();
        if (segments.isEmpty() || !"MSH".equals(segments.get(0).name)) {
            throw invalid("the first segment must be MSH");
        }
        Delimiters delimiters = Delimiters.of(segments.get(0));
        StringBuilder out = new StringBuilder();
        for (Node segment : segments) {
            appendSegment(out, segment, delimiters);
        }
        return out.toString();
    }

    private static void appendSegment(StringBuilder out, Node segment, Delimiters delimiters) throws MllpException {
        if (!SEGMENT_NAME.matcher(segment.name).matches()) {
            throw invalid("'" + segment.name + "' is not a segment name");
        }
        TreeMap<Integer, String> fields = new TreeMap<>();
        boolean header = "MSH".equals(segment.name);
        for (Node field : segment.elementsOnly()) {
            int number = position(field, segment);
            if (header && number <= 2) {
                continue;
            }
            String value = value(field, delimiters, delimiters.component);
            String previous = fields.get(number);
            fields.put(number, previous == null ? value : previous + delimiters.repetition + value);
        }
        out.append(segment.name);
        if (header) {
            out.append(delimiters.field).append(delimiters.encodingCharacters());
        }
        appendJoined(out, fields, delimiters.field, header ? 2 : 0);
        out.append('\r');
    }

    /** Text of a field, component or subcomponent; separator 0 means that no further level is allowed. */
    private static String value(Node node, Delimiters delimiters, char separator) throws MllpException {
        List<Node> elements = node.elements();
        if (elements.isEmpty()) {
            return node.text(delimiters);
        }
        if (separator == 0) {
            throw invalid("'" + node.name + "' must not contain further elements");
        }
        char next = separator == delimiters.component ? delimiters.subcomponent : 0;
        TreeMap<Integer, String> parts = new TreeMap<>();
        for (Node element : elements) {
            if (parts.put(position(element, node), value(element, delimiters, next)) != null) {
                throw invalid("'" + element.name + "' occurs twice; repeat the field instead");
            }
        }
        StringBuilder out = new StringBuilder();
        appendJoined(out, parts, separator, 1);
        return out.toString();
    }

    /** Puts the values at their positions; the separator is written before every position after the first one. */
    private static void appendJoined(StringBuilder out, TreeMap<Integer, String> values, char separator, int first) {
        int written = first;
        for (Map.Entry<Integer, String> entry : values.entrySet()) {
            for (; written < entry.getKey(); written++) {
                out.append(separator);
            }
            out.append(entry.getValue());
        }
    }

    private static int position(Node child, Node parent) throws MllpException {
        String prefix = parent.name + ".";
        if (child.name.startsWith(prefix)) {
            String number = child.name.substring(prefix.length());
            if (POSITION.matcher(number).matches()) {
                return Integer.parseInt(number);
            }
        }
        throw invalid("'" + child.name + "' is not allowed in '" + parent.name + "'");
    }

    private static MllpException invalid(String reason) {
        return new MllpException("The XML message cannot be converted to HL7: " + reason);
    }

    private static Node parse(Source source) throws MllpException {
        XMLInputFactory factory = XMLInputFactory.newInstance();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        try {
            XMLStreamReader reader = source.open(factory);
            try {
                Node root = null;
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == XMLStreamConstants.DTD) {
                        throw invalid("a document type declaration is not allowed");
                    }
                    if (event == XMLStreamConstants.START_ELEMENT) {
                        root = readElement(reader, 1);
                    }
                }
                if (root == null) {
                    throw invalid("it is empty");
                }
                return root;
            } finally {
                reader.close();
            }
        } catch (XMLStreamException e) {
            // The parser's message can quote patient data, so only the position is reported.
            String place = e.getLocation() == null ? "" : " near line " + e.getLocation().getLineNumber();
            throw invalid("it is not well-formed XML" + place);
        }
    }

    private static Node readElement(XMLStreamReader reader, int depth) throws XMLStreamException, MllpException {
        Node node = new Node(reader.getLocalName());
        if (depth > MAX_DEPTH) {
            throw invalid("the elements are nested too deeply");
        }
        if (ESCAPE.equals(node.name)) {
            node.escapeCode = reader.getAttributeValue(null, "V");
        }
        while (true) {
            switch (reader.next()) {
                case XMLStreamConstants.START_ELEMENT:
                    node.content.add(readElement(reader, depth + 1));
                    break;
                case XMLStreamConstants.CHARACTERS:
                case XMLStreamConstants.CDATA:
                case XMLStreamConstants.SPACE:
                    node.content.add(reader.getText());
                    break;
                case XMLStreamConstants.ENTITY_REFERENCE:
                    throw invalid("entity references are not allowed");
                case XMLStreamConstants.END_ELEMENT:
                    return node;
                default:
                    // Comments and processing instructions carry no message content.
            }
        }
    }

    /** Element with its content in document order: text and child elements. */
    private static final class Node {
        private final String name;
        private final List<Object> content = new ArrayList<>();
        private String escapeCode;

        Node(String name) {
            this.name = name;
        }

        /** Child elements without escapes; empty for a value. */
        List<Node> elements() throws MllpException {
            List<Node> elements = new ArrayList<>();
            boolean value = false;
            for (Object item : content) {
                if (item instanceof Node && !ESCAPE.equals(((Node) item).name)) {
                    elements.add((Node) item);
                } else if (item instanceof Node || !((String) item).trim().isEmpty()) {
                    value = true;
                }
            }
            if (value && !elements.isEmpty()) {
                throw invalid("'" + name + "' contains both text and elements");
            }
            return elements.isEmpty() ? Collections.<Node>emptyList() : elements;
        }

        /** Child elements of the root or a segment, where text would otherwise be lost silently. */
        List<Node> elementsOnly() throws MllpException {
            List<Node> elements = elements();
            for (Object item : content) {
                if (elements.isEmpty() && (item instanceof Node || !((String) item).trim().isEmpty())) {
                    throw invalid("'" + name + "' must contain elements, not text");
                }
            }
            return elements;
        }

        /** Unescaped text, for the separators in MSH-1 and MSH-2. */
        String plainText() throws MllpException {
            StringBuilder out = new StringBuilder();
            for (Object item : content) {
                if (item instanceof Node) {
                    throw invalid("'" + name + "' must contain text only");
                }
                out.append((String) item);
            }
            return out.toString().trim();
        }

        String text(Delimiters delimiters) throws MllpException {
            StringBuilder out = new StringBuilder();
            StringBuilder raw = new StringBuilder();
            boolean blank = true;
            for (Object item : content) {
                if (item instanceof Node) {
                    blank = false;
                    out.append(delimiters.escape).append(checkedCode((Node) item, delimiters))
                            .append(delimiters.escape);
                } else {
                    String text = (String) item;
                    raw.append(text);
                    blank &= text.trim().isEmpty();
                    for (int i = 0; i < text.length(); i++) {
                        delimiters.encode(out, text.charAt(i));
                    }
                }
            }
            if (blank && raw.indexOf("\n") >= 0) {
                // Only indentation.
                return "";
            }
            for (int i = 0; i < raw.length(); i++) {
                char c = raw.charAt(i);
                if (c < 0x20 && c != '\t') {
                    // A line break would start a new segment.
                    throw invalid("'" + name + "' contains a line break or control character; use <" + ESCAPE
                            + " V=\".br\"/> for a line break");
                }
            }
            return out.toString();
        }

        private String checkedCode(Node escape, Delimiters delimiters) throws MllpException {
            String code = escape.escapeCode;
            boolean valid = code != null && !code.isEmpty() && escape.content.isEmpty();
            for (int i = 0; valid && i < code.length(); i++) {
                valid = code.charAt(i) >= 0x20 && !delimiters.isDelimiter(code.charAt(i));
            }
            if (!valid) {
                throw invalid("'" + name + "' contains an invalid " + ESCAPE + " element");
            }
            return code;
        }
    }

    /** Separators of a message; 0 if a message does not define one. */
    private static final class Delimiters {
        private static final String DEFAULT = "|^~\\&";
        /** Escape codes in the order field, component, repetition, escape, subcomponent, truncation. */
        private static final String CODES = "FSRETP";

        private final String characters;
        private final char field;
        private final char component;
        private final char repetition;
        private final char escape;
        private final char subcomponent;

        private Delimiters(String characters) {
            this.characters = characters;
            field = at(0);
            component = at(1);
            repetition = at(2);
            escape = at(3);
            subcomponent = at(4);
        }

        private char at(int index) {
            return index < characters.length() ? characters.charAt(index) : 0;
        }

        /** Tolerant, for received messages. */
        static Delimiters of(String er7) {
            if (!er7.startsWith("MSH") || er7.length() < 4) {
                return new Delimiters(DEFAULT);
            }
            char field = er7.charAt(3);
            int end = 4;
            while (end < er7.length() && end < 9 && er7.charAt(end) != field && er7.charAt(end) >= 0x20) {
                end++;
            }
            return new Delimiters(er7.substring(3, end));
        }

        /** Strict, for messages to be sent. */
        static Delimiters of(Node header) throws MllpException {
            String field = null;
            String encoding = null;
            for (Node element : header.elementsOnly()) {
                if ("MSH.1".equals(element.name)) {
                    field = element.plainText();
                } else if ("MSH.2".equals(element.name)) {
                    encoding = element.plainText();
                }
            }
            String characters = (field == null || field.isEmpty() ? DEFAULT.substring(0, 1) : field)
                    + (encoding == null || encoding.isEmpty() ? DEFAULT.substring(1) : encoding);
            boolean valid = (field == null || field.length() <= 1)
                    && (characters.length() == 5 || characters.length() == 6);
            for (int i = 0; valid && i < characters.length(); i++) {
                char c = characters.charAt(i);
                valid = c > 0x20 && c < 0x7F && !Character.isLetterOrDigit(c) && characters.indexOf(c) == i;
            }
            if (!valid) {
                throw invalid("MSH.1 or MSH.2 contains invalid separators");
            }
            return new Delimiters(characters);
        }

        String encodingCharacters() {
            return characters.substring(1);
        }

        boolean isDelimiter(char c) {
            return characters.indexOf(c) >= 0;
        }

        char decode(char code) {
            int index = CODES.indexOf(code);
            return index < 0 ? 0 : at(index);
        }

        void encode(StringBuilder out, char c) {
            int index = characters.indexOf(c);
            if (index < 0) {
                out.append(c);
            } else {
                out.append(escape).append(CODES.charAt(index)).append(escape);
            }
        }
    }
}
