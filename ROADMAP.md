# Roadmap

Direction, not a promise: there are no dates, and feedback from testers can change the order.
Ideas and priorities are welcome as GitHub issues.

## 1. First public version (source code)

- [x] Send HL7 v2 over MLLP, check the acknowledgment, TLS, Cloud Connector, masked logging
- [x] Step-by-step guide and example integration flow
- [x] Optional XML format for request and acknowledgment
- [x] Send a message in the XML format from a Cloud Integration tenant
- [ ] Check the acknowledgment in the XML format on a tenant
- [ ] Re-import the example integration flow into a tenant
- [ ] Have someone new to the project follow the guide, preferably on Windows
- [ ] Search the complete Git history for credentials and internal details
- [ ] Merge, choose the repository name, make the repository public

## 2. Feedback and hardening

- [ ] Verify on a tenant: TLS 1.3, client certificates, direct internet connection, Camel 4
- [ ] Automatic build and tests on GitHub, without publishing adapter files
- [ ] Example flow with a mapping to XML
- [ ] Tests with real receiving systems, using synthetic data
- [ ] Clarify with SAP whether ready-made adapter files may be published

## 3. Depending on demand

- [ ] Connection reuse for high message volumes
- [ ] Batches (FHS/BHS)
- [ ] Validation by message type, or the official HL7 v2.xml encoding
- [ ] Receiving messages. A tenant cannot accept MLLP connections directly, so this needs an
      additional component in the hospital network and a concept of its own.

## Not planned

- FHIR conversion; this belongs in mappings, not in a transport adapter
- Automatic resending, because it can create duplicates
