package com.phredact.anonymization.api;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;

import javax.xml.transform.TransformerException;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import com.helger.ddd.model.DDDSyntax;
import com.helger.ddd.model.DDDSyntaxList;
import com.helger.ddd.unwrap.DDDDocumentUnwrapperSBDH;
import com.helger.ddd.unwrap.DDDDocumentUnwrapperXHE;
import com.helger.xml.redact.EAnonymizationFormat;
import com.helger.xml.redact.XMLAnonymizer;
import com.helger.xml.sax.CollectingSAXErrorHandler;
import com.helger.xml.serialize.read.DOMReader;
import com.helger.xml.serialize.read.DOMReaderSettings;

/**
 * ph-redact Anonymization REST API: the request body is one UBL or CII document, the response body
 * is the same document anonymized. ph-redact does the anonymization; this servlet only puts HTTP
 * around it.
 *
 * <p>
 * The document never touches the disk and never reaches the log: it is read into memory, parsed,
 * transformed into memory and written back.
 */
@WebServlet (urlPatterns = "/anonymize", loadOnStartup = 1)
public final class AnonymizationService extends HttpServlet
{
  private static final Logger LOGGER = LoggerFactory.getLogger (AnonymizationService.class);

  private static final long serialVersionUID = 1L;

  private static final int MAX_DOCUMENT_SIZE = 10 * 1024 * 1024;

  // Compiling a stylesheet is the expensive step and the compiled form is thread-safe, so each
  // format is compiled once, at startup (loadOnStartup), instead of on every request.
  private static final Map<EAnonymizationFormat, XMLAnonymizer> ANONYMIZERS = new EnumMap<> (EAnonymizationFormat.class);
  static
  {
    for (final EAnonymizationFormat format : EAnonymizationFormat.values ())
      ANONYMIZERS.put (format, new XMLAnonymizer (format));
  }

  @Override
  protected void doPost (final HttpServletRequest request, final HttpServletResponse response) throws IOException
  {
    // One byte past the limit is enough to tell a body that is too large from one that fits.
    final byte [] body = request.getInputStream ().readNBytes (MAX_DOCUMENT_SIZE + 1);
    if (body.length > MAX_DOCUMENT_SIZE)
    {
      sendText (response, HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE, "The document is larger than 10 MB.");
      return;
    }
    if (body.length == 0)
    {
      sendText (response, HttpServletResponse.SC_BAD_REQUEST, "The document is empty.");
      return;
    }

    // Transformed into memory first, so a failure can still answer 500 instead of a cut-off 200.
    final StringWriter anonymized = new StringWriter ();
    try
    {
      // ph-xml's default parser refuses DOCTYPEs and external entities, so this is safe against XXE.
      // Its default error handlers would log the parser's messages, and those quote fragments of the
      // document (an unescaped "&Name" comes back as "entity Name"): collect them instead.
      final DOMReaderSettings settings = new DOMReaderSettings ().setErrorHandler (new CollectingSAXErrorHandler ());
      settings.exceptionCallbacks ().removeAll ();
      final Document document = DOMReader.readXMLDOM (body, settings);
      if (document == null)
      {
        sendText (response,
                  HttpServletResponse.SC_BAD_REQUEST,
                  "The document is not well-formed XML, or it contains a DOCTYPE, which is not accepted.");
        return;
      }

      final EAnonymizationFormat format = findFormat (document.getDocumentElement ());
      if (format == null)
      {
        sendText (response, HttpServletResponse.SC_BAD_REQUEST, "Only UBL and CII documents can be anonymized.");
        return;
      }

      ANONYMIZERS.get (format).anonymize (new DOMSource (document), new StreamResult (anonymized));
    }
    catch (final TransformerException | RuntimeException ex)
    {
      // Any runtime exception too, as phive does: uncaught, it would reach the client as the HTML 500 page.
      LOGGER.error ("Anonymization failed", ex);
      sendText (response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "The document could not be anonymized.");
      return;
    }

    // A browser would render the XML, and scripts the document carries would run on this origin.
    response.setHeader ("Content-Disposition", "attachment");
    response.setContentType ("application/xml");
    response.setCharacterEncoding (StandardCharsets.UTF_8.name ());
    response.getWriter ().print (anonymized.toString ());
  }

  // Detects the format as DDD does: envelopes are unwrapped, then the root element is matched
  // against DDD's syntax list. DDD's own findDocumentDetails is not used because it also runs XPath
  // lookups this service does not need, and those exhaust the heap on a document with many distinct
  // element names. XMLAnonymizer.detectFormat is not used because it refuses SBDH and XHE wrapped
  // documents; ph-redact copies the envelope unchanged.
  private static EAnonymizationFormat findFormat (final Element rootElement)
  {
    Element element = rootElement;
    while (true)
    {
      Element inner = DDDDocumentUnwrapperSBDH.INSTANCE.unwrap (element);
      if (inner == null)
        inner = DDDDocumentUnwrapperXHE.INSTANCE.unwrap (element);
      if (inner == null)
        break;
      element = inner;
    }
    final DDDSyntax syntax = DDDSyntaxList.getDefaultSyntaxList ().findMatchingSyntax (element);
    return syntax == null ? null : EAnonymizationFormat.getFromDDDSyntaxIDOrNull (syntax.getID ());
  }

  private static void sendText (final HttpServletResponse response, final int status, final String message) throws IOException
  {
    response.setStatus (status);
    response.setContentType ("text/plain");
    response.setCharacterEncoding (StandardCharsets.UTF_8.name ());
    response.getWriter ().print (message);
  }
}
