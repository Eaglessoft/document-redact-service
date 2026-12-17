package com.phredact.anonymization.api;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Serves the 404 and 500 pages through the same base-href substitution the index page uses.
 *
 * <p>
 * <code>web.xml</code> dispatches to them internally while the browser's address stays on the URL
 * that failed, so as static files their relative links would resolve against that URL instead of
 * the application root. Rendered as templates they get a correct <code>&lt;base&gt;</code> under
 * any context path.
 */
@WebServlet (urlPatterns = { "/404.html", "/500.html" })
public final class ErrorPageServlet extends HttpServlet
{
  private static final long serialVersionUID = 1L;

  private static final String NOT_FOUND_TEMPLATE = "/404.html";
  private static final String SERVER_ERROR_TEMPLATE = "/500.html";

  @Override
  protected void doGet (final HttpServletRequest request, final HttpServletResponse response) throws ServletException, IOException
  {
    final boolean serverError = isServerErrorRequest (request);
    final String template = serverError ? SERVER_ERROR_TEMPLATE : NOT_FOUND_TEMPLATE;

    // On an ERROR dispatch the container has already set the status; only a direct hit on
    // /404.html or /500.html needs one. sendError() is deliberately not used - inside an error
    // dispatch it would re-enter this servlet.
    if (request.getAttribute (RequestDispatcher.ERROR_STATUS_CODE) == null)
      response.setStatus (serverError ? HttpServletResponse.SC_INTERNAL_SERVER_ERROR : HttpServletResponse.SC_NOT_FOUND);

    final String html = AppBaseHref.render (request.getServletContext (), template);

    // The ?v= query strings keep the browser honest about CSS and JS, but nothing
    // was protecting the document that references them: with no Cache-Control the
    // browser caches this page heuristically, so after a deploy a returning
    // visitor gets the new stylesheet against the old markup.
    response.setHeader ("Cache-Control", "no-cache, must-revalidate");
    response.setContentType ("text/html");
    response.setCharacterEncoding (StandardCharsets.UTF_8.name ());
    try (PrintWriter writer = response.getWriter ())
    {
      writer.print (html);
      writer.flush ();
    }
  }

  private static boolean isServerErrorRequest (final HttpServletRequest request)
  {
    // The dispatched-to path, not the URI that failed, is what selects the template.
    final String servletPath = request.getServletPath ();
    if (servletPath != null && servletPath.endsWith ("/500.html"))
      return true;

    final Object status = request.getAttribute (RequestDispatcher.ERROR_STATUS_CODE);
    return status instanceof Integer && ((Integer) status).intValue () >= 500;
  }
}
