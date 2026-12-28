# XML format

With *Message Format* = *XML*, the integration flow works with XML and the receiver still gets the
HL7 v2 pipe format. The adapter converts the request before sending and the acknowledgment (ACK)
afterwards. With *HL7*, the default, nothing is converted.

The format is generic: it works for every message type and version, including Z segments, and needs no
schema. It is **not** the official HL7 v2.xml encoding: there are no segment groups and no data type
names. The adapter does not check whether a message is complete or valid for its message type.

## Example

```xml
<?xml version="1.0" encoding="UTF-8"?>
<HL7Message>
  <MSH>
    <MSH.3>SAP</MSH.3>
    <MSH.5>KIS</MSH.5>
    <MSH.7>20260101120000</MSH.7>
    <MSH.9><MSH.9.1>ADT</MSH.9.1><MSH.9.2>A01</MSH.9.2></MSH.9>
    <MSH.10>MSG0001</MSH.10>
    <MSH.11>T</MSH.11>
    <MSH.12>2.5</MSH.12>
  </MSH>
  <PID>
    <PID.3><PID.3.1>4711</PID.3.1><PID.3.5>PI</PID.3.5></PID.3>
    <PID.3><PID.3.1>4712</PID.3.1></PID.3>
    <PID.5><PID.5.1>Muster</PID.5.1><PID.5.2>Erika</PID.5.2></PID.5>
  </PID>
</HL7Message>
```

becomes

```
MSH|^~\&|SAP||KIS||20260101120000||ADT^A01|MSG0001|T|2.5
PID|||4711^^^^PI~4712||Muster^Erika
```

## Rules

| Topic | Rule |
|---|---|
| Names | Segment `PID`, field `PID.5`, component `PID.5.1`, subcomponent `PID.5.1.1` |
| Order | Segments are sent in document order; fields and components are placed by their number |
| Gaps | Leave out what is empty; the separators are added |
| Repetitions | Repeat the field element |
| Short form | A value may stand directly in the field: `<PID.8>F</PID.8>` |
| Separators | `MSH.1` and `MSH.2` are optional; default `\|` and `^~\&` |
| Special characters | Separators inside a value are escaped automatically, for example `&` as `\T\` |
| Other HL7 escapes | `<escape V=".br"/>` for `\.br\`, a line break in formatted text |
| Delete a value | `""` as text, the HL7 null value |
| Namespaces | Accepted and ignored |

XML created by the adapter always contains `MSH.1`, `MSH.2` and the component level
(`<PID.8><PID.8.1>F</PID.8.1></PID.8>`), so mappings can rely on one structure. Trailing empty fields
and components are left out. A line of a received message that is not a segment appears as
`<UnparsedLine>`. Characters that XML does not allow are replaced by U+FFFD.

## Errors

The message is not sent if

- the XML is not well-formed or contains a document type declaration (DTD),
- an element is in the wrong place, or text stands directly in a segment,
- a value contains a line break, because that would start a new segment,
- a character does not exist in the configured *Character Set*.

Error texts name the element, never the value.
