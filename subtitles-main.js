// Legendas do OpenSubtitles (processo principal). A chave nunca vai para a página.
const { app, ipcMain, net, safeStorage } = require('electron');
const path = require('path');
const fs = require('fs');

const API = (!app.isPackaged && process.env.FLOWTV_SUBS_API) || 'https://api.opensubtitles.com/api/v1';
const accountFile = () => path.join(app.getPath('userData'), 'legendas.bin');
const cacheDir = () => path.join(app.getPath('userData'), 'legendas');
let account = null, token = null;

function readAccount() {
    if (account) return account;
    try { account = JSON.parse(safeStorage.decryptString(fs.readFileSync(accountFile()))); } catch (e) { account = {}; }
    return account;
}
function writeAccount(data) {
    account = data; token = null;
    // Sem criptografia no sistema, a chave vale só até fechar o app.
    if (safeStorage.isEncryptionAvailable()) fs.writeFileSync(accountFile(), safeStorage.encryptString(JSON.stringify(data)));
}

class SubsError extends Error { constructor(code, info) { super(code); this.code = code; this.info = info; } }
async function api(route, { body, auth, key = readAccount().key } = {}) {
    if (!key) throw new SubsError('sem-chave');
    const headers = { 'Api-Key': key, 'User-Agent': `FlowTV v${app.getVersion()}`, Accept: 'application/json' };
    if (body) headers['Content-Type'] = 'application/json';
    if (auth) headers.Authorization = `Bearer ${auth}`;
    let r;
    try { r = await net.fetch(API + route, { method: body ? 'POST' : 'GET', headers, body: body && JSON.stringify(body), signal: AbortSignal.timeout(20000) }); }
    catch (e) { throw new SubsError('sem-conexao'); }
    const data = await r.json().catch(() => ({}));
    if (r.ok) return data;
    throw new SubsError({ 401: auth || route === '/login' ? 'login' : 'chave', 403: 'chave', 406: 'limite', 429: 'espera' }[r.status] || 'servico', data.reset_time);
}
async function login({ key, user, pass }) {
    const d = await api('/login', { key, body: { username: user, password: pass } });
    if (!d.token) throw new SubsError('login');
    return d.token;
}

const LANGS = { 'pt-br': 0, 'pt-pt': 1, en: 2 };
function tidy(list) {
    const all = list.map(x => x.attributes).filter(a => a?.files?.length === 1 && a.language?.toLowerCase() in LANGS).map(a => ({
        fileId: a.files[0].file_id, lang: a.language.toLowerCase(), release: a.release || a.files[0].file_name || '',
        auto: !!(a.ai_translated || a.machine_translated), forced: !!a.foreign_parts_only || /for[cç]ad|forced/i.test(a.release || ''),
        trusted: !!a.from_trusted, downloads: a.download_count || 0
    }));
    // "Forçada" traduz só as falas em outra língua; entra apenas se não houver outra.
    const full = all.filter(a => !a.forced), use = full.length ? full : all;
    use.sort((a, b) => LANGS[a.lang] - LANGS[b.lang] || a.auto - b.auto || b.trusted - a.trusted || b.downloads - a.downloads);
    const count = {};
    return use.filter(a => (count[a.lang] = (count[a.lang] || 0) + 1) <= (a.lang === 'pt-br' ? 15 : 6));
}
async function search({ tmdbId, title, season, episode }) {
    const run = async extra => {
        const p = { ...extra, languages: 'en,pt-br,pt-pt' };
        if (episode) Object.assign(p, { episode_number: episode, season_number: season || 1 });
        const q = Object.keys(p).sort().map(k => `${k}=${encodeURIComponent(p[k]).replace(/%2C/g, ',')}`).join('&');
        return tidy((await api(`/subtitles?${q}`)).data || []);
    };
    const byId = tmdbId ? await run({ [episode ? 'parent_tmdb_id' : 'tmdb_id']: tmdbId }) : [];
    return byId.length || !title ? byId : run({ query: title.toLowerCase(), type: episode ? 'episode' : 'movie' });
}
async function download({ fileId, cacheOnly }) {
    const id = Number(fileId);
    if (!Number.isSafeInteger(id) || id <= 0) throw new SubsError('servico');
    const file = path.join(cacheDir(), `${id}.srt`);
    if (fs.existsSync(file)) return { text: fs.readFileSync(file, 'utf8') };
    if (cacheOnly) return { text: '' };
    const acc = readAccount(), body = { file_id: id, sub_format: 'srt' };
    if (acc.user && !token) token = await login(acc);
    let d;
    try { d = await api('/download', { body, auth: token }); }
    catch (e) {
        if (e.code !== 'login' || !acc.user) throw e;
        token = await login(acc); d = await api('/download', { body, auth: token }); // sessão venceu
    }
    const url = new URL(d.link);
    if (!(API.startsWith('http://127.') || (url.protocol === 'https:' && /(^|\.)opensubtitles\.com$/.test(url.hostname)))) throw new SubsError('servico');
    let text;
    try { const r = await net.fetch(d.link, { signal: AbortSignal.timeout(20000) }); if (!r.ok) throw 0; text = await r.text(); } catch (e) { throw new SubsError('sem-conexao'); }
    fs.mkdirSync(cacheDir(), { recursive: true });
    fs.writeFileSync(file, text);
    return { text, remaining: d.remaining };
}
async function save({ key, user, pass }) {
    const old = readAccount();
    const next = { key: (key || '').trim() || old.key, user: (user || '').trim(), pass: pass || (user && user === old.user ? old.pass : '') };
    if (!next.key) { writeAccount({}); return {}; }
    if (next.user && !next.pass) throw new SubsError('login');
    if (next.user) await login(next); else await api('/subtitles?languages=pt-br&tmdb_id=603', { key: next.key });
    writeAccount(next);
    return { temporary: !safeStorage.isEncryptionAvailable() };
}
const status = () => { const a = readAccount(); return { hasKey: !!a.key, user: a.user || '' }; };

module.exports = () => {
    for (const [name, fn] of Object.entries({ status, save, search, download })) {
        ipcMain.handle(`subs-${name}`, async (e, arg) => {
            try { return { ok: true, data: await fn(arg || {}) }; } catch (err) { return { ok: false, code: err.code || 'servico', info: err.info }; }
        });
    }
};
