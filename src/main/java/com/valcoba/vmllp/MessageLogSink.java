package com.valcoba.vmllp;

import java.util.Map;

import org.apache.camel.Exchange;

/** Destination for log entries; decouples the adapter from the SAP runtime. */
interface MessageLogSink {
    void write(Exchange exchange, Map<String, String> attributes, Map<String, String> attachments) throws Exception;
}
