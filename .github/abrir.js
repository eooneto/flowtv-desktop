// Confere se o app instalado abriu na tela de entrada e salva uma foto.
(async () => {
    const page = (await (await fetch('http://127.0.0.1:9222/json')).json()).find(p => p.type === 'page');
    const ws = new WebSocket(page.webSocketDebuggerUrl);
    await new Promise((ok, no) => { ws.onopen = ok; ws.onerror = no; });
    let id = 0; const wait = {};
    ws.onmessage = m => { const d = JSON.parse(m.data); wait[d.id]?.(d.result); };
    const call = (method, params = {}) => new Promise(r => { wait[++id] = r; ws.send(JSON.stringify({ id, method, params })); });
    const check = `(async () => { const s = await electronAPI.subs.status(); return JSON.stringify({ entrada: document.getElementById('login-form').getClientRects().length > 0, hls: !!window.Hls?.isSupported(), legendas: s.ok, fundo: document.querySelector('#ambient img').naturalWidth > 0, audioVideoTracks: 'audioTracks' in HTMLMediaElement.prototype }); })()`;
    const out = JSON.parse((await call('Runtime.evaluate', { expression: check, awaitPromise: true })).result.value);
    console.log(out);
    require('fs').writeFileSync('tela.png', Buffer.from((await call('Page.captureScreenshot')).data, 'base64'));
    process.exit(Object.values(out).every(Boolean) ? 0 : 1);
})().catch(e => { console.error(e); process.exit(1); });
