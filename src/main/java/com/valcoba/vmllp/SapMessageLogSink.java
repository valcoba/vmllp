package com.valcoba.vmllp;

import java.util.Map;

import org.apache.camel.Exchange;

import com.sap.it.api.ITApiFactory;
import com.sap.it.api.msglog.adapter.AdapterMessageLogFactory;
import com.sap.it.api.msglog.adapter.AdapterMessageLogWithStatus;

/** Writes to the message processing log (MPL) of the tenant. */
class SapMessageLogSink implements MessageLogSink {

    @Override
    public void write(Exchange exchange, Map<String, String> attributes, Map<String, String> attachments)
            throws Exception {
        AdapterMessageLogFactory factory = ITApiFactory.getService(AdapterMessageLogFactory.class, null);
        if (factory == null) {
            throw new IllegalStateException("Message log service is not available");
        }
        try (AdapterMessageLogWithStatus log = factory.getMessageLogWithStatus(exchange, "HL7 v2 MLLP", "vMLLP",
                exchange.getExchangeId())) {
            log.putAdapterAttributes(attributes);
            for (Map.Entry<String, String> attachment : attachments.entrySet()) {
                log.addAttachmentAsString(attachment.getKey(), attachment.getValue(), "text/plain");
            }
        }
    }
}
