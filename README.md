# ph-redact Anonymization API

This project is developed by [Eaglessoft](https://eaglessoft.com/) and uses [ph-redact](https://github.com/phax/ph-redact) (phax) as the anonymization engine for UBL and CII documents.

## Features

- Anonymizes UBL 2.1/2.5 and CII D16B/D25A documents with ph-redact. The format is detected automatically, also inside SBDH and XHE envelopes.
- Provides a web UI (`/`) and an API endpoint (`/anonymize`).
- Processes the document in memory only: it is never written to disk and never logged.
- Supports runtime configuration for context path, log format, and log level via environment variables.

## What Is Anonymized

ph-redact is used as published on Maven Central, with its own stylesheets. It replaces:

- document and reference identifiers
- party names, party, company and tax identifiers, endpoint IDs
- contact and person details (names, phone, fax, e-mail)
- addresses
- bank accounts, payment cards and payment identifiers
- notes and attached documents

These are left as they are, and that is accepted as ph-redact's output:

- amounts, quantities, prices, tax rates and currencies
- dates; only a person's birth date in UBL is replaced
- line items: item names, descriptions and identifiers, and UBL line IDs
- free text outside ph-redact's list, such as allowance and charge reasons, tax exemption reasons and the seller's additional legal information
- country codes
- the SBDH or XHE envelope, including the sender and receiver identifiers in it
- in an enveloped UBL document, the document's own ID: ph-redact's UBL stylesheet replaces it only on the outermost element
- digital signatures (`ds:Signature`, with the signer's certificate); the signatory party in `cac:Signature` is replaced like any other party

## Known Limitations

- ph-redact replaces the elements its stylesheets list and does not search free text. Personal data written into a retained field, such as an item description, stays in the output.
- Only the document types that DDD, ph-redact's type detection, recognises are accepted: the UBL 2 types DDD knows, and CII. A UBL DebitNote is not among them and is refused with `400`.
- Type detection can run out of memory on a document with thousands of distinct element names: about 8,000 names in a 95 KB document exhaust a 256 MiB heap. The JDK's built-in XPath implementation, which DDD uses, needs memory that grows with the square of the number of names, so a larger heap does not fix it. The request's connection is dropped and the service keeps running.

## Requirements

- Docker

## Documentation

- Development setup and local run flow: [`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md)
- Contribution workflow: [`CONTRIBUTING.md`](CONTRIBUTING.md)
- Technical structure summary: [`docs/TECHNICAL_OVERVIEW.md`](docs/TECHNICAL_OVERVIEW.md)
- Infrastructure examples:
  - Kubernetes: [`infra/k8s-example.yaml`](infra/k8s-example.yaml)
  - Docker Compose: [`infra/docker-compose.yml`](infra/docker-compose.yml)

## Build the Container

```bash
docker build -t document-redact-service -f Containerfile .
```

Note: Maven tests are executed during the container build stage.

## Run the Container

### 1) Run on root context (default)

```bash
docker run --rm -p 8080:8080 document-redact-service
```

### 2) Run with a custom context path

```bash
docker run --rm -p 8080:8080 \
  -e CONTEXT_PATH=/anonymizer \
  document-redact-service
```

## Access URLs

Default (`CONTEXT_PATH=/`):

- UI: `http://localhost:8080/`
- Anonymize endpoint: `http://localhost:8080/anonymize`

Custom context example (`CONTEXT_PATH=/anonymizer`):

- UI: `http://localhost:8080/anonymizer/`
- Anonymize endpoint: `http://localhost:8080/anonymizer/anonymize`

Note: `/index.html` is intentionally blocked (404). Use `/` as the entry URL.

## API Usage

### Anonymize a document

The request body is the XML document itself, not a form, and at most 10 MB.

```bash
curl -s -X POST "http://localhost:8080/anonymize" \
  -H "Content-Type: application/xml" \
  --data-binary @./invoice.xml \
  -o invoice-anonymized.xml
```

| Status | Response body | When |
| --- | --- | --- |
| `200` | the anonymized document (`application/xml`) | the document was anonymized |
| `400` | a message (`text/plain`) | the body is empty, is not well-formed XML, contains a DOCTYPE, or is not a UBL or CII document |
| `413` | a message (`text/plain`) | the body is larger than 10 MB |
| `500` | a message (`text/plain`) | the anonymization failed |

## Environment Variables

- `CONTEXT_PATH` (default: `/`)
  - Application context path.
  - Example: `/anonymizer`
- `APP_CONTEXT_PATH` (optional)
  - Public path prefix for the UI's links when a reverse proxy strips it before the request reaches Tomcat.
  - If provided, it overrides `CONTEXT_PATH` for the UI's links only.
- `LOG_FORMAT` (default: `json`)
  - Supported values: `json`, `plain`
- `LOG_LEVEL` (default: `WARN`)
  - Examples: `DEBUG`, `INFO`, `WARN`, `ERROR`
- `LOGBACK_CONFIG_FILE` (optional)
  - Absolute path to a custom logback config file.
  - If provided, it overrides `LOG_FORMAT`.

## Example Runtime Configurations

### JSON logs + root context

```bash
docker run --rm -p 8080:8080 \
  -e LOG_FORMAT=json \
  -e LOG_LEVEL=WARN \
  document-redact-service
```

### Plain logs + custom context

```bash
docker run --rm -p 8080:8080 \
  -e CONTEXT_PATH=/anonymizer \
  -e LOG_FORMAT=plain \
  -e LOG_LEVEL=INFO \
  document-redact-service
```

## Troubleshooting

- If the UI does not open, make sure you are using `/` (not `/index.html`).
- If using a custom context path, add the same prefix to all endpoint URLs.
- A `400` that says "not well-formed XML" means the body could not be read as XML, or the document has a DOCTYPE, which is not accepted. Post the file's bytes with `--data-binary`: `-F` sends a form instead of the file, and `-d` drops its line breaks and null bytes.
- Custom 404/500 error pages are configured via `web.xml`.
- If log output is not in the expected format, verify `LOG_FORMAT` or `LOGBACK_CONFIG_FILE`.
