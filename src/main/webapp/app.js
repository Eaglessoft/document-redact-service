(() => {
    'use strict';

    // Past this the panes hold plain text: colouring a document this large costs
    // more than it gives.
    const HIGHLIGHT_LIMIT = 300000;
    const HIGHLIGHT_INLINE_LIMIT = 60000;

    function escapeHtml(value) {
        return String(value == null ? '' : value)
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;');
    }

    /**
     * Colours one tag: name, then each attribute name / equals / quoted value.
     * Everything it does not recognise falls through as punctuation, so a
     * half-typed tag still renders rather than disappearing.
     */
    function highlightTag(raw) {
        const open = /^(<\/?)([A-Za-z_][\w.:-]*)/.exec(raw);
        if (!open) {
            return '<span class="x-punc">' + escapeHtml(raw) + '</span>';
        }

        let html = '<span class="x-punc">' + escapeHtml(open[1]) + '</span>' +
                   '<span class="x-tag">' + escapeHtml(open[2]) + '</span>';

        const rest = raw.slice(open[0].length);
        const attr = /([A-Za-z_][\w.:-]*)(\s*=\s*)("[^"]*"|'[^']*')/g;
        let last = 0;
        let match;

        while ((match = attr.exec(rest)) !== null) {
            html += escapeHtml(rest.slice(last, match.index));
            html += '<span class="x-attr">' + escapeHtml(match[1]) + '</span>';
            html += '<span class="x-punc">' + escapeHtml(match[2]) + '</span>';
            html += '<span class="x-val">' + escapeHtml(match[3]) + '</span>';
            last = match.index + match[0].length;
        }

        html += '<span class="x-punc">' + escapeHtml(rest.slice(last)) + '</span>';
        return html;
    }

    /**
     * A deliberately forgiving XML scanner: it colours what it is being shown
     * while it is still being typed, so every construct also matches when its
     * terminator is missing. It is not a parser and makes no claim about
     * well-formedness - the service checks that.
     */
    function highlightXml(source) {
        const token = /<!--[\s\S]*?(?:-->|$)|<!\[CDATA\[[\s\S]*?(?:\]\]>|$)|<[?!][\s\S]*?(?:>|$)|<\/?[A-Za-z_][\w.:-]*(?:"[^"]*"|'[^']*'|[^<>])*?(?:>|$)/g;
        let html = '';
        let last = 0;
        let match;

        while ((match = token.exec(source)) !== null) {
            html += escapeHtml(source.slice(last, match.index));

            const raw = match[0];
            if (raw.indexOf('<!--') === 0) {
                html += '<span class="x-comment">' + escapeHtml(raw) + '</span>';
            } else if (raw.indexOf('<![CDATA[') === 0 || raw.indexOf('<?') === 0 || raw.indexOf('<!') === 0) {
                html += '<span class="x-meta">' + escapeHtml(raw) + '</span>';
            } else {
                html += highlightTag(raw);
            }

            last = token.lastIndex;
            if (match.index === token.lastIndex) {
                token.lastIndex += 1;  // never spin on a zero-length match
            }
        }

        return html + escapeHtml(source.slice(last));
    }

    function paint(text) {
        return text.length > HIGHLIGHT_LIMIT ? escapeHtml(text) : highlightXml(text);
    }

    document.addEventListener('DOMContentLoaded', () => {
        const form = document.getElementById('anonymizeForm');
        const fileMethod = document.getElementById('fileMethod');
        const pasteMethod = document.getElementById('pasteMethod');
        const fileInput = document.getElementById('fileInput');
        const fileText = document.getElementById('fileText');
        const pasteContent = document.getElementById('pasteContent');
        const pasteHighlight = document.getElementById('pasteHighlight');
        const lineNumbers = document.getElementById('lineNumbers');
        const submitBtn = document.getElementById('submitBtn');
        const resultSection = document.getElementById('resultSection');
        const resultXml = document.getElementById('resultXml');
        const copyBtn = document.getElementById('copyBtn');
        const copyTooltip = document.getElementById('copyTooltip');
        const errorSection = document.getElementById('errorSection');
        const errorMessage = document.getElementById('errorMessage');
        let anonymized = '';
        let downloadName = '';
        let highlightTimer;
        let lineCount = 0;
        let copyResetTimer;
        // Numbers each submission, so only the latest one shows its result: a slower
        // earlier request must not replace the result of the document sent after it.
        let latestRequest = 0;

        function updateSubmit() {
            submitBtn.disabled = pasteMethod.checked ? !pasteContent.value.trim() : !fileInput.files.length;
        }

        function syncEditorScroll() {
            pasteHighlight.scrollTop = pasteContent.scrollTop;
            pasteHighlight.scrollLeft = pasteContent.scrollLeft;
            lineNumbers.scrollTop = pasteContent.scrollTop;
        }

        function paintHighlight(text) {
            // The trailing newline keeps the last line scrollable into view, the
            // same way a textarea reserves it.
            pasteHighlight.innerHTML = paint(text) + '\n';
            syncEditorScroll();
        }

        function renderEditor() {
            const text = pasteContent.value;
            // Typing must never wait on the highlighter. Small documents - which is
            // almost every invoice - repaint inline because it is imperceptible;
            // larger ones repaint once the typing pauses.
            clearTimeout(highlightTimer);
            if (text.length <= HIGHLIGHT_INLINE_LIMIT) {
                paintHighlight(text);
            } else {
                highlightTimer = setTimeout(() => paintHighlight(text), 150);
            }
            // One number per line of content and nothing below it: a gutter that
            // filled the pane would become the pane's minimum height. It is rebuilt
            // only when the line count changes, so typing in a long document stays fast.
            const lines = text.split('\n').length;
            if (lines !== lineCount) {
                lineCount = lines;
                lineNumbers.textContent = Array.from({ length: lines }, (_, i) => i + 1).join('\n');
            }
            syncEditorScroll();
        }

        function switchMethod() {
            const paste = pasteMethod.checked;
            document.getElementById('pasteContentGroup').classList.toggle('is-hidden', !paste);
            document.getElementById('fileUploadGroup').classList.toggle('is-hidden', paste);
            pasteMethod.closest('.method-tab').classList.toggle('active', paste);
            fileMethod.closest('.method-tab').classList.toggle('active', !paste);
            updateSubmit();
        }

        function setLoading(loading) {
            submitBtn.disabled = loading;
            submitBtn.querySelector('.btn-text').textContent = loading ? 'Anonymizing...' : 'Anonymize';
            submitBtn.querySelector('.btn-loader').classList.toggle('is-hidden', !loading);
            if (!loading) {
                updateSubmit();
            }
        }

        function resetCopy() {
            clearTimeout(copyResetTimer);
            copyTooltip.textContent = 'Copy';
            copyBtn.classList.remove('is-feedback', 'is-copied', 'is-failed');
        }

        fileMethod.addEventListener('change', switchMethod);
        pasteMethod.addEventListener('change', switchMethod);
        // Tab is left to the browser, not used for indenting: it must move on to
        // Anonymize, or a keyboard user could not get past the box.
        pasteContent.addEventListener('input', () => {
            renderEditor();
            updateSubmit();
        });
        pasteContent.addEventListener('scroll', syncEditorScroll);

        fileInput.addEventListener('change', () => {
            const file = fileInput.files[0];
            fileText.textContent = file ? file.name : 'Select XML file';
            fileText.classList.toggle('has-file', Boolean(file));
            updateSubmit();
        });

        form.addEventListener('submit', async (event) => {
            event.preventDefault();
            const file = pasteMethod.checked ? null : fileInput.files[0];
            const request = ++latestRequest;

            setLoading(true);
            resultSection.classList.add('is-hidden');
            errorSection.classList.add('is-hidden');
            resetCopy();

            try {
                // The service answers 413 as soon as it has read 10 MB, and a browser
                // still uploading a much larger file then sees only a dropped connection.
                if (file && file.size > 10 * 1024 * 1024) {
                    throw new Error('The document is larger than 10 MB.');
                }
                const response = await fetch('anonymize', {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/xml' },
                    // Pasted text goes out as UTF-8, so an encoding it declares would be wrong.
                    body: file || pasteContent.value.replace(/^\s*<\?xml\s[^>]*>/, '')
                }).catch(() => {
                    // A request that got no answer fails with the browser's own wording,
                    // such as "Failed to fetch".
                    throw new Error('The service could not be reached. Check your connection and try again.');
                });
                const text = await response.text();
                if (request !== latestRequest) {
                    return;
                }

                if (!response.ok) {
                    // The service explains itself in plain text; anything else (a
                    // proxy's HTML page) is not worth showing.
                    const plain = (response.headers.get('Content-Type') || '').startsWith('text/plain');
                    throw new Error(plain ? text : 'The service answered with HTTP ' + response.status + '.');
                }

                anonymized = text;
                downloadName = (file ? file.name.replace(/\.xml$/i, '') : 'document') + '-anonymized.xml';
                resultXml.innerHTML = paint(text);
                resultSection.classList.remove('is-hidden');
                // The viewer scrolls on its own, so a new document must not open where
                // the previous one was left.
                resultXml.scrollTop = 0;
                resultSection.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
            } catch (error) {
                if (request !== latestRequest) {
                    return;
                }
                errorMessage.textContent = error.message;
                errorSection.classList.remove('is-hidden');
                errorSection.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
            } finally {
                if (request === latestRequest) {
                    setLoading(false);
                }
            }
        });

        document.getElementById('downloadBtn').addEventListener('click', () => {
            const link = document.createElement('a');
            link.href = URL.createObjectURL(new Blob([anonymized], { type: 'application/xml;charset=utf-8' }));
            link.download = downloadName;
            link.click();
            setTimeout(() => URL.revokeObjectURL(link.href));
        });

        // Copies the same raw text that Download XML saves, never the coloured view.
        copyBtn.addEventListener('click', async () => {
            let copied = true;
            try {
                await navigator.clipboard.writeText(anonymized);
            } catch {
                // No clipboard outside a secure context (https or localhost), or the browser refused.
                copied = false;
            }
            resetCopy();
            copyTooltip.textContent = copied ? 'Copied' : 'Failed';
            copyBtn.classList.add('is-feedback', copied ? 'is-copied' : 'is-failed');
            copyResetTimer = setTimeout(resetCopy, copied ? 1600 : 2200);
        });

        renderEditor();
    });
})();
