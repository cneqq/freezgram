function exportMiniAppPage(key) {
    const job = { result: null };
    window[key] = job;
    const maxFile = 2 * 1024 * 1024;
    const maxTotal = 8 * 1024 * 1024;
    const maxAssets = 24;
    const privateParameter = /^(tgwebappdata|init_?data|access_?token|auth_?token|token|authorization|signature|session_?id|session|password|api_?key|key|auth|code|x-amz-signature|x-goog-signature)$/i;
    const launchData = new URLSearchParams(location.hash.slice(1)).get('tgWebAppData')
        || new URLSearchParams(location.search).get('tgWebAppData');
    const launchVariants = launchData
        ? [launchData, encodeURIComponent(launchData), JSON.stringify(launchData).slice(1, -1), launchData.replace(/&/g, '&amp;')]
        : [];
    function redact(text) {
        for (const value of launchVariants) {
            text = text.split(value).join('[redacted]');
        }
        return text.replace(/(tgWebAppData(?:=|%3D))[^\s"'<>#]+/gi, '$1[redacted]');
    }

    function resourceUrl(value) {
        if (!value) return null;
        try {
            const url = new URL(value, document.baseURI);
            if (!/^https?:$/.test(url.protocol) || url.username || url.password) return null;
            if (launchVariants.some(value => url.href.includes(value))) return null;
            for (const name of url.searchParams.keys()) {
                if (privateParameter.test(name)) return null;
            }
            url.hash = '';
            return url;
        } catch {
            return null;
        }
    }

    function toBase64(bytes) {
        const parts = [];
        for (let offset = 0; offset < bytes.length; offset += 16384) {
            parts.push(String.fromCharCode.apply(null, bytes.subarray(offset, offset + 16384)));
        }
        return btoa(parts.join(''));
    }

    const types = {
        'image/avif': 'avif', 'image/gif': 'gif', 'image/jpeg': 'jpg', 'image/png': 'png',
        'image/svg+xml': 'svg', 'image/webp': 'webp', 'image/x-icon': 'ico',
        'image/vnd.microsoft.icon': 'ico'
    };
    const selector = 'script[src], link[rel~="stylesheet"][href], img[src], img[srcset], link[rel~="icon"][href]';

    async function collect() {
        const snapshot = document.documentElement.cloneNode(true);
        const assets = [];
        const byUrl = new Map();
        const live = document.querySelectorAll(selector);
        const copies = snapshot.querySelectorAll(selector);
        let omitted = 0;
        for (let i = 0; i < live.length; i++) {
            const node = live[i];
            const copy = copies[i];
            const attr = node.tagName === 'LINK' ? 'href' : 'src';
            const kind = node.tagName === 'SCRIPT' ? 'js'
                : node.tagName === 'LINK' && node.relList.contains('stylesheet') ? 'css' : 'image';
            const url = resourceUrl(node.currentSrc || node.getAttribute(attr));
            if (kind === 'image' && node.tagName === 'IMG') copy.removeAttribute('srcset');
            if (!url) {
                if (!/^data:image\//i.test(copy.getAttribute(attr) || '')) copy.removeAttribute(attr);
                omitted++;
                continue;
            }
            copy.setAttribute(attr, url.href);
            const existing = byUrl.get(url.href);
            if (existing) {
                existing.refs.push({ copy, attr });
            } else if (assets.length < maxAssets) {
                const asset = { url, kind, refs: [{ copy, attr }], index: assets.length + 1 };
                assets.push(asset);
                byUrl.set(url.href, asset);
            } else {
                omitted++;
            }
        }

        snapshot.querySelectorAll('base, iframe, frame, object, embed, picture > source, meta[http-equiv="refresh" i], meta[name="csrf-token" i]')
            .forEach(node => node.remove());
        snapshot.querySelectorAll('input, button, option').forEach(node => node.removeAttribute('value'));
        snapshot.querySelectorAll('textarea').forEach(node => { node.textContent = ''; });
        snapshot.querySelectorAll('a[href], form[action], button[formaction], input[formaction]').forEach(node => {
            for (const attr of ['href', 'action', 'formaction']) {
                if (!node.hasAttribute(attr)) continue;
                const url = resourceUrl(node.getAttribute(attr));
                if (url) node.setAttribute(attr, url.href);
                else node.removeAttribute(attr);
            }
        });

        const files = [];
        let remaining = maxTotal;
        const abort = new AbortController();
        const timeout = setTimeout(() => abort.abort(), 6500);
        try {
            // A small group runs in parallel, and subsequent groups share the same deadline.
            for (let i = 0; i < assets.length; i += 4) {
                await Promise.all(assets.slice(i, i + 4).map(async asset => {
                    if (abort.signal.aborted || remaining <= 0) {
                        omitted++;
                        return;
                    }
                    try {
                        const response = await fetch(asset.url.href, {
                            credentials: 'omit', redirect: 'error', referrerPolicy: 'no-referrer', signal: abort.signal
                        });
                        const mime = (response.headers.get('content-type') || '').split(';')[0].trim();
                        const extension = asset.kind === 'image' ? types[mime] : asset.kind;
                        if (!response.ok || !extension || !response.body
                                || (asset.kind === 'css' && mime !== 'text/css')
                                || (asset.kind === 'js' && !/^(?:text|application)\/(?:x-)?(?:javascript|ecmascript)$/.test(mime))
                                || Number(response.headers.get('content-length')) > maxFile) throw new Error();

                        const reader = response.body.getReader();
                        const chunks = [];
                        let size = 0;
                        while (true) {
                            const { done, value } = await reader.read();
                            if (done) break;
                            size += value.byteLength;
                            if (size > maxFile || size > remaining) {
                                await reader.cancel();
                                throw new Error();
                            }
                            chunks.push(value);
                        }
                        let bytes = new Uint8Array(size);
                        let offset = 0;
                        for (const chunk of chunks) {
                            bytes.set(chunk, offset);
                            offset += chunk.byteLength;
                        }
                        if (asset.kind !== 'image' || extension === 'svg') {
                            bytes = new TextEncoder().encode(redact(new TextDecoder().decode(bytes)));
                        }
                        if (bytes.length > remaining || bytes.length > maxFile) throw new Error();
                        remaining -= bytes.length;
                        const name = 'assets/' + asset.index + '.' + extension;
                        files.push({ name, data: toBase64(bytes) });
                        for (const ref of asset.refs) ref.copy.setAttribute(ref.attr, name);
                    } catch {
                        omitted++;
                    }
                }));
                if (abort.signal.aborted) {
                    omitted += Math.max(0, assets.length - i - 4);
                    break;
                }
            }
        } finally {
            clearTimeout(timeout);
        }

        const html = new TextEncoder().encode(redact('<!doctype html>\n' + snapshot.outerHTML));
        if (html.length > maxFile) return { error: true };
        files.unshift({ name: 'index.html', data: toBase64(html) });
        return { files, omitted };
    }

    collect().then(result => { job.result = JSON.stringify(result); }, () => { job.result = '{"error":true}'; });
}
