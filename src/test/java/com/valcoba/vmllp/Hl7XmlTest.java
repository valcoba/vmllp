package com.valcoba.vmllp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Random;

import org.junit.jupiter.api.Test;

/** All messages are synthetic. */
class Hl7XmlTest {

    private static final String MSH = "MSH|^~\\&|SAP|HOSPITAL|||20260101120000||ADT^A01|MSG0001|T|2.5\r";

    private static String xml(String segments) {
        return "<HL7Message><MSH><MSH.10>1</MSH.10></MSH>" + segments + "</HL7Message>";
    }

    private static String secondSegment(String segments) throws MllpException {
        return Hl7Xml.toEr7(xml(segments)).split("\r")[1];
    }

    private static void assertRoundTrip(String er7) throws MllpException {
        assertEquals(er7, Hl7Xml.toEr7(Hl7Xml.toXml(er7)));
    }

    private static String assertInvalid(String xml) {
        String message = assertThrows(MllpException.class, () -> Hl7Xml.toEr7(xml)).getMessage();
        assertFalse(message.contains("Erika"), message);
        return message;
    }

    @Test
    void writesDocumentedFormat() {
        assertEquals("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<HL7Message>\n  <MSH>\n    <MSH.1>|</MSH.1>\n"
                + "    <MSH.2>^~\\&amp;</MSH.2>\n    <MSH.9><MSH.9.1>ADT</MSH.9.1><MSH.9.2>A01</MSH.9.2></MSH.9>\n"
                + "  </MSH>\n  <PID>\n    <PID.3><PID.3.1>1</PID.3.1><PID.3.4><PID.3.4.1>H</PID.3.4.1>"
                + "<PID.3.4.2>9</PID.3.4.2></PID.3.4></PID.3>\n    <PID.3><PID.3.1>2</PID.3.1></PID.3>\n"
                + "    <PID.8><PID.8.1>F</PID.8.1></PID.8>\n  </PID>\n</HL7Message>\n",
                Hl7Xml.toXml("MSH|^~\\&|||||||ADT^A01\rPID|||1^^^H&9~2|||||F\r"));
    }

    /** Keeps docs/xml-format.md correct. */
    @Test
    void convertsExampleFromDocumentation() throws Exception {
        String[] blocks = new String(Files.readAllBytes(Paths.get("docs/xml-format.md")), StandardCharsets.UTF_8)
                .replace("\r\n", "\n").split("```(xml)?\n");
        assertEquals(blocks[3].replace('\n', '\r'), Hl7Xml.toEr7(blocks[1]));
    }

    @Test
    void roundTripKeepsContent() throws MllpException {
        assertRoundTrip(MSH + "PID|1||4711^^^HOSPITAL&1.2&ISO^PI~4712||Müster^Erika||19700101|F\r");
        assertRoundTrip(MSH + "PID|||~a~~b\rPID|\"\"|x\r");
        assertRoundTrip(MSH + "OBX|1|TX|||A \\T\\ B \\F\\ \\S\\ \\R\\ \\E\\ < > \"q\" 'x' 😀\r");
        assertRoundTrip(MSH + "NTE|1||line 1\\.br\\line 2 \\H\\bold\\N\\ \\X0D\\\rZAB|custom\r");
        assertRoundTrip("MSH#*!?%#SAP#A*B\rPID#1##a%b!c*d?T?e\r");
        assertRoundTrip("MSH|^~\\&#|SAP|a\\P\\b\r");
    }

    @Test
    void roundTripOfRandomValues() throws MllpException {
        Random random = new Random(1);
        String alphabet = "ab |^~\\&#<>\"'ü";
        for (int i = 0; i < 2000; i++) {
            StringBuilder value = new StringBuilder("x");
            for (int n = random.nextInt(12); n > 0; n--) {
                value.append(alphabet.charAt(random.nextInt(alphabet.length())));
            }
            String escaped = value.toString().replace("&", "&amp;").replace("<", "&lt;");
            String er7 = Hl7Xml.toEr7(xml("<PID><PID.5><PID.5.2>" + escaped + "</PID.5.2></PID.5></PID>"));
            // The value must stay in its position, whatever it contains.
            assertEquals(6, er7.split("\r")[1].split("\\|", -1).length);
            assertTrue(Hl7Xml.toXml(er7).contains("<PID.5.2>" + value.toString().replace("&", "&amp;")
                    .replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;") + "</PID.5.2>"));
        }
    }

    @Test
    void acceptsShortFormsAndAnyOrder() throws MllpException {
        assertEquals("PID|||7||Muster^Erika|||F", secondSegment("<PID><PID.8>F</PID.8>"
                + "<PID.5><PID.5.2>Erika</PID.5.2><PID.5.1>Muster</PID.5.1></PID.5><PID.3>7</PID.3></PID>"));
        assertEquals("MSH|^~\\&||||||||1\r", Hl7Xml.toEr7(xml("")));
        assertEquals("PID|1", secondSegment("<n:PID xmlns:n='urn:x'><n:PID.1>1</n:PID.1></n:PID>"));
    }

    @Test
    void ignoresIndentationAndComments() throws MllpException {
        assertEquals("PID|||||Muster",
                secondSegment("\n <PID>\n  <!-- c --><PID.3>\n  </PID.3>\n  <PID.5>\n <PID.5.1>Muster</PID.5.1>\n"
                        + "</PID.5>\n </PID>\n"));
    }

    @Test
    void rejectsLineBreaksInValues() {
        // Otherwise a value could add a segment.
        assertTrue(assertInvalid(xml("<PID><PID.5>Erika\nZZZ|1</PID.5></PID>")).contains("PID.5"));
        assertInvalid(xml("<PID><PID.5>Erika&#13;ZZZ|1</PID.5></PID>"));
        assertInvalid("<?xml version='1.1'?>" + xml("<PID><PID.5>Erika&#x1C;</PID.5></PID>"));
        assertInvalid(xml("<PID><PID.5>Erika<escape V='.br|x'/></PID.5></PID>"));
        assertInvalid(xml("<PID><PID.5>Erika<escape/></PID.5></PID>"));
    }

    @Test
    void rejectsWrongStructure() {
        assertInvalid("<Other/>");
        assertInvalid("<HL7Message/>");
        assertInvalid("<HL7Message><PID/></HL7Message>");
        assertInvalid(xml("<Patient>Erika</Patient>"));
        assertInvalid(xml("<PID><PV1.1>Erika</PV1.1></PID>"));
        assertInvalid(xml("<PID><PID.0>Erika</PID.0></PID>"));
        assertInvalid(xml("<PID><PID.1000>Erika</PID.1000></PID>"));
        assertInvalid(xml("<PID>Erika</PID>"));
        assertInvalid(xml("Erika"));
        assertInvalid(xml("<PID><PID.5>Erika<PID.5.1>x</PID.5.1></PID.5></PID>"));
        assertInvalid(xml("<PID><PID.5><PID.5.1>a</PID.5.1><PID.5.1>Erika</PID.5.1></PID.5></PID>"));
        assertInvalid(xml("<PID><PID.5><PID.5.1><PID.5.1.1><PID.5.1.1.1>Erika</PID.5.1.1.1></PID.5.1.1>"
                + "</PID.5.1></PID.5></PID>"));
        assertInvalid("<HL7Message><MSH><MSH.1>ab</MSH.1></MSH></HL7Message>");
        assertInvalid("<HL7Message><MSH><MSH.2>^^\\&amp;</MSH.2></MSH></HL7Message>");
    }

    @Test
    void rejectsMalformedXmlWithoutQuotingIt() {
        assertInvalid("Erika");
        assertInvalid("");
        assertInvalid("<Erika");
        assertInvalid(xml("<PID><PID.5>Erika</Erika></PID>"));
        assertInvalid(xml("<PID><PID.5>&Erika;</PID.5></PID>"));
    }

    @Test
    void rejectsDocumentTypeDeclarations() {
        String body = xml("<PID><PID.5>&e;</PID.5></PID>");
        assertInvalid("<!DOCTYPE HL7Message [<!ENTITY e SYSTEM 'file:///etc/hosts'>]>" + body);
        assertInvalid("<!DOCTYPE HL7Message [<!ENTITY e 'x'>]>" + body);
        assertInvalid("<!DOCTYPE HL7Message>" + xml(""));
    }

    @Test
    void ackConversionNeverFails() throws Exception {
        Random random = new Random(2);
        String alphabet = "MSHPIDA1|^~\\&\r\n<>\u0001\uD83D ";
        for (int i = 0; i < 5000; i++) {
            StringBuilder text = new StringBuilder(random.nextBoolean() ? "MSH" : "");
            for (int n = random.nextInt(40); n > 0; n--) {
                text.append(alphabet.charAt(random.nextInt(alphabet.length())));
            }
            javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(new org.xml.sax.InputSource(new java.io.StringReader(Hl7Xml.toXml(text.toString()))));
        }
    }
}
