# vMLLP – HL7 v2 MLLP adapter for SAP Integration Suite

Receiver adapter for SAP Cloud Integration. It sends HL7 v2 messages over MLLP to hospital
and laboratory systems and evaluates the acknowledgment (ACK).

> **Status: proof of concept.** Unit tests pass. The Camel 3.14 variant has sent
> messages from a Cloud Integration tenant through the Cloud Connector, with and without
> TLS 1.2. TLS 1.3, client certificates and direct internet connections have not been verified on a
> tenant yet. Do not use it in production.

## Scope

| Supported | Not supported yet |
|---|---|
| Sending HL7 v2 (pipe format, ER7) over MLLP | Receiving messages (sender channel) |
| ACK check: code and message control ID | HL7 v2 to XML conversion |
| Internet and SAP Cloud Connector (TCP, Cloud Foundry) | |
| TLS 1.2/1.3 (MLLPS), optional client certificate | Connection reuse |
| Logging levels with masking | |

TLS is on by default. **Never switch it off for real data sent over the internet.**

## Build

Requires JDK 17 and Maven.

    ./build.sh

| Tenant runtime | File |
|---|---|
| Camel 4 | `dist/vMLLP-camel4.jar` |
| Camel 3.14 | `dist/vMLLP-camel3.esa` |

Import the matching file into an integration package as an *Integration Adapter* and deploy it
before the integration flows that use it.

If deployment of the `.jar` fails with *"The integration adapter is not compatible with the selected
runtime profile"*, delete the artifact and import the `.esa` instead.

## Channel settings

| Setting | Default | Meaning |
|---|---|---|
| Address | – | `host:port`; for on-premise, the virtual host of the Cloud Connector |
| Proxy Type | Internet | Internet or On-Premise |
| Location ID | – | Only for On-Premise with several Cloud Connectors |
| Use TLS | on | See below |
| Private Key Alias | – | Key pair in the tenant keystore, if the receiver demands a client certificate |
| Connect / Response Timeout | 10000 / 30000 ms | The response timeout covers the complete ACK |
| Character Set | UTF-8 | Encodes text bodies and decodes the ACK; binary bodies are sent as they are |
| Fail on Negative Acknowledgment | on | Fails unless the ACK is AA or CA and matches MSH-10 |
| Message Logging | Off | See below |

The ACK becomes the message body. The headers `Hl7MessageControlId` and `Hl7AckCode` are set.

**Resending:** the adapter never resends by itself. After a response timeout the receiver may
already have processed the message, so a retry can create duplicates.

## TLS

- The receiver's certificate, or the CA that issued it, must be in the tenant keystore.
- The certificate must be issued for the host name in *Address*. Through the Cloud Connector this is
  the **virtual** host name, so choose a virtual host that matches the certificate.
- These checks cannot be switched off. If they fail, the message is not sent.
- Many hospital systems offer MLLP without TLS only. With TLS off, the Cloud Connector still encrypts
  its tunnel, but the last step inside the hospital network is plain text.

## Data protection

HL7 messages contain patient data. Logging is off by default and controlled per channel:

| Level | Written to the message processing log |
|---|---|
| Off | Nothing |
| Metadata only | Message type, control ID, size, duration, ACK code |
| Structure with masked values | Metadata and the segment structure; values are replaced by `***` |
| Full content | Metadata and complete messages, **including patient data** |

- Error texts contain only the ACK code and the control ID, never text supplied by the receiver.
- Masking keeps technical MSH and MSA fields. Control IDs must not contain patient data.
- The setting covers this adapter only. The trace mode of Cloud Integration, other flow steps
  and data stores can still record message content.

## Local test server

    python3 tools/mllp_test_server.py --port 2575

Without further options the server does not use TLS, so switch off *Use TLS* in the channel.
To test with TLS, create a certificate for the host name in *Address* and start the server with it:

    tools/make_test_cert.sh hl7test
    python3 tools/mllp_test_server.py --tls-cert test-tls/hl7test.cer --tls-key test-tls/hl7test.key

Import only the `.cer` file into the tenant keystore. Never share or commit the `.key` file.

It prints received messages, so use synthetic data only.

## Support

Community support through GitHub issues, without guaranteed response times.
**Never post real HL7 messages, patient data or credentials in an issue.**

## License and trademarks

Apache License 2.0, see [LICENSE](LICENSE). The SAP libraries needed for the build are not part of
this project; Maven downloads them under SAP's own license terms.

This is an independent project, not affiliated with or endorsed by SAP or HL7 International.
SAP is a trademark of SAP SE. HL7 is a trademark of Health Level Seven International.
