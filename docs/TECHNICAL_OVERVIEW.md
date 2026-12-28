# Technical Overview

Short summary of project structure and runtime flow.

## Main Folders

- `src/main/java/com/phredact/anonymization/api`
  - Backend servlet and request handling classes.
- `src/main/webapp`
  - UI assets (`index.html`, `app.js`, `styles.css`, `tools-theme.css`) and error pages (`404.html`, `500.html`).
- `src/main/webapp/WEB-INF`
  - `web.xml` error-page config.
- `src/main/resources`
  - Logging configuration (`logback*.xml`).
- `.vscode`
  - Shared VS Code tasks and launch configuration (committed).
- `.devcontainer`
  - Dev container definition for local development environment.
- `scripts`
  - Runtime entrypoint script used by container image.
- `docs`
  - Project documentation.

## Backend Class Layout

- `AnonymizationService`
  - API servlet exposing `/anonymize`: reads the document, detects UBL or CII with DDD (also inside an SBDH or XHE envelope), lets ph-redact anonymize it, and answers with the anonymized XML or a plain-text error.
- `IndexServlet`
  - Serves root entry (`/`) and blocks direct `/index.html` access with `404`.
- `ErrorPageServlet`
  - Serves the `404` and `500` pages.
- `AppBaseHref`
  - Renders the HTML templates with the `<base href>` for the configured context path.

## Runtime Flow (High Level)

1. Application starts in servlet container (Tomcat).
2. ph-redact's UBL and CII stylesheets are compiled once, at startup.
3. UI is served from `/`.
4. Client posts a document to `/anonymize`.
5. UBL or CII is detected with DDD, the type detection ph-redact itself uses: an SBDH or XHE envelope is unwrapped and the root element is matched against DDD's syntax list. `XMLAnonymizer.detectFormat` is not used because it does not unwrap, and DDD's `findDocumentDetails` is not used because its XPath lookups can exhaust the heap.
6. ph-redact transforms the whole document, leaving an envelope unchanged, and the anonymized XML is returned.

## Privacy

- The document is read into memory, transformed in memory and written back; there is no temporary file.
- Nothing of the document is logged: XML parser messages, which can quote parts of it, are kept out of the log.

## Container Runtime Notes

- Container deploys app from `/opt/app`.
- `CONTEXT_PATH` controls root/custom context path (default `/`).
- Runtime script creates Tomcat context XML dynamically.
- Logging defaults:
  - `LOG_FORMAT=json`
  - `LOG_LEVEL=WARN`
