package com.phredact.anonymization.api;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.Test;

class AnonymizationServiceIntegrationTest
{
  @Test
  void anonymizeEndpointReplacesPartyNameInSbdhWrappedUblInvoice () throws Exception
  {
    final String invoice = """
        <StandardBusinessDocument xmlns="http://www.unece.org/cefact/namespaces/StandardBusinessDocumentHeader">
          <StandardBusinessDocumentHeader>
            <HeaderVersion>1.0</HeaderVersion>
          </StandardBusinessDocumentHeader>
          <Invoice xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
                   xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2"
                   xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
            <cac:AccountingSupplierParty>
              <cac:Party>
                <cac:PartyName>
                  <cbc:Name>Acme Supplies Ltd</cbc:Name>
                </cac:PartyName>
              </cac:Party>
            </cac:AccountingSupplierParty>
          </Invoice>
        </StandardBusinessDocument>
        """;
    final HttpServletRequest request = mock (HttpServletRequest.class);
    final HttpServletResponse response = mock (HttpServletResponse.class);

    final StringWriter body = new StringWriter ();
    when (request.getInputStream ()).thenReturn (mock (ServletInputStream.class,
                                                       delegatesTo (new ByteArrayInputStream (invoice.getBytes (StandardCharsets.UTF_8)))));
    when (response.getWriter ()).thenReturn (new PrintWriter (body));

    new AnonymizationService ().doPost (request, response);

    final String xml = body.toString ();
    assertTrue (xml.contains ("Anonymized Party"));
    assertFalse (xml.contains ("Acme Supplies Ltd"));
  }
}
