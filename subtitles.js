// Legendas da internet no player.
let netSub = null, subsView = null, subsNote = '';
const SUB_LANGS = { 'pt-br': 'Português (Brasil)', 'pt-pt': 'Português (Portugal)', en: 'Inglês' };
const SUB_ERRORS = {
    arquivo: 'Este arquivo não parece uma legenda. Use .srt, .vtt ou .zip.', 'sem-chave': 'Falta configurar a chave do OpenSubtitles.', chave: 'O OpenSubtitles não aceitou a chave.', login: 'Usuário ou senha do OpenSubtitles não conferem.',
    limite: 'Os downloads de hoje acabaram.', espera: 'Muitos pedidos seguidos. Espere alguns segundos.', 'sem-conexao': 'Não consegui falar com o OpenSubtitles.', servico: 'O OpenSubtitles não respondeu direito. Tente de novo.'
};
const subsError = r => (SUB_ERRORS[r.code] || SUB_ERRORS.servico) + (r.code === 'limite' && r.info ? ` Volta em ${r.info.replace('hours', 'horas').replace('hour', 'hora').replace('minutes', 'minutos').replace(' and ', ' e ')}.` : '');

function parseSrt(text) {
    const sec = t => t.replace(',', '.').split(':').reduce((all, n) => all * 60 + +n, 0);
    return text.replace(/^\uFEFF/, '').replace(/\r/g, '').split(/\n\s*\n/).map(block => {
        const m = /((?:\d+:)?\d+:\d\d[,.]\d+)\s*-->\s*((?:\d+:)?\d+:\d\d[,.]\d+)[^\n]*\n([\s\S]+)/.exec(block);
        return m && { start: sec(m[1]), end: sec(m[2]), text: m[3].replace(/<[^>]*>|\{\\[^}]*\}/g, '').trim() };
    }).filter(c => c?.text);
}

// ---------- Escolha guardada por filme ou episódio ----------
const subChoices = () => { try { return JSON.parse(localStorage.getItem('legendas') || '{}'); } catch (e) { return {}; } };
const subKey = item => `${currentAccountKey}|${getStableItemId(item)}`;
function rememberSub(item) {
    const all = subChoices(), key = subKey(item);
    delete all[key];
    if (netSub) all[key] = { fileId: netSub.fileId, label: netSub.label, delay: captionDelay };
    const keys = Object.keys(all); if (keys.length > 300) delete all[keys[0]];
    localStorage.setItem('legendas', JSON.stringify(all));
}
function resetSubs(item) {
    netSub = null; subsView = null; subsNote = ''; captionDelay = 0;
    const saved = window.electronAPI?.subs && subChoices()[subKey(item)];
    if (saved) useSub(item, saved, true);
}
async function useSub(item, sub, cacheOnly = false) {
    if (!cacheOnly) { subsNote = 'Baixando a legenda…'; renderPanel(); }
    const r = await electronAPI.subs.download({ fileId: sub.fileId, cacheOnly });
    if (playing() !== item) return;
    const cues = r.ok ? parseSrt(r.data.text) : [];
    if (cues.length) {
        if (hls) hls.subtitleTrack = -1;
        netSub = { fileId: sub.fileId, label: sub.label, cues };
        captionDelay = sub.delay || 0; subsView = null;
        subsNote = Number.isFinite(r.data.remaining) ? `Restam ${r.data.remaining} downloads hoje.` : '';
        if (!cacheOnly) rememberSub(item);
    } else if (!cacheOnly) subsNote = r.ok ? 'Esta legenda veio vazia. Tente outra.' : subsError(r);
    drawCaption(); renderPanel();
}

async function openSubFile() {
    const item = playing(), r = await electronAPI.subs.open();
    if (playing() !== item || (r.ok && !r.data.fileId)) return;
    if (r.ok) return useSub(item, { fileId: r.data.fileId, label: r.data.name });
    subsNote = subsError(r); renderPanel();
}

// ---------- Busca ----------
async function tmdbIdOf(item) {
    const base = item.series || item;
    if (base.id && (base.poster_path || base.backdrop_path)) return base.id;
    if (base.type === 'movie') { try { const id = Number((await xtreamApi(`action=get_vod_info&vod_id=${base.stream_id}`)).info?.tmdb_id); if (id) return id; } catch (e) {} }
    try {
        const kind = base.type === 'series' ? 'tv' : 'movie', year = /\((\d{4})\)/.exec(base.name)?.[1];
        const found = await tmdb(`search/${kind}`, { query: cleanTitleForMatching(base.name), ...(year ? { [kind === 'tv' ? 'first_air_date_year' : 'year']: year } : {}) });
        return found?.results?.[0]?.id || null;
    } catch (e) { return null; }
}
async function searchSubs() {
    const item = playing(), view = subsView = { loading: true, list: [] };
    subsNote = ''; renderPanel();
    const st = await electronAPI.subs.status();
    if (!st.data?.hasKey) view.setup = true;
    else {
        const r = await electronAPI.subs.search({ tmdbId: await tmdbIdOf(item), title: cleanTitleForMatching((item.series || item).name), season: Number(item.season) || undefined, episode: item.type === 'episode' ? Number(item.episode_num) : undefined });
        if (r.ok) view.list = r.data; else { view.error = subsError(r); view.setup = r.code === 'chave' || r.code === 'login'; }
    }
    view.loading = false;
    if (subsView === view && playing() === item) renderPanel(true);
}
function subtitleGroups(item) {
    const note = subsNote ? [{ text: subsNote }] : [];
    if (subsView) {
        const back = { button: 'Voltar', go: () => { subsView = null; subsNote = ''; } };
        if (subsView.loading) return [{ text: 'Buscando legendas…' }, back];
        if (subsView.setup) return [{ text: subsView.error || 'Para buscar legendas, use uma chave grátis do OpenSubtitles. Sem chave, dá para abrir um arquivo baixado de qualquer site.' }, { button: 'Abrir arquivo de legenda', go: () => { subsView = null; openSubFile(); } }, { button: 'Configurar', go: () => { subsView = null; openConfig(); } }, back];
        if (!subsView.list.length) return [{ text: subsView.error || 'Não encontrei legenda para este título.' }, { button: 'Tentar de novo', go: searchSubs }, back];
        const label = s => SUB_LANGS[s.lang] + (s.auto ? ' (automática)' : '');
        return [...note, back, { title: item.type === 'episode' ? `Para ${episodeTag(item)}` : 'Para este filme', opts: subsView.list.map(s => [label(s), netSub?.fileId === s.fileId, () => useSub(item, { fileId: s.fileId, label: label(s) }), s.release]) }];
    }
    const tracks = hls?.subtitleTracks || [], canSearch = !isLive() && !!window.electronAPI?.subs, groups = [];
    const on = netSub || (hls && hls.subtitleTrack >= 0);
    if (tracks.length || netSub) groups.push({ title: 'Idioma', opts: [
        ['Sem legenda', !on, () => { netSub = null; if (hls) hls.subtitleTrack = -1; rememberSub(item); drawCaption(); }],
        ...tracks.map((t, i) => [trackName(t.name, t.lang, i), !netSub && i === hls.subtitleTrack, () => { netSub = null; rememberSub(item); hls.subtitleTrack = i; hls.subtitleDisplay = false; }]),
        ...(netSub ? [[netSub.label, true, () => {}]] : [])] });
    else groups.push({ text: canSearch ? 'Este vídeo não trouxe legenda.' : 'Este canal não tem legenda.' });
    if (on) {
        const delay = v => () => { captionDelay = v; if (netSub) rememberSub(item); drawCaption(); };
        const shown = `${captionDelay > 0 ? '+' : ''}${String(captionDelay).replace('.', ',').replace('-', '−')} s`;
        groups.push({ title: 'Tamanho', line: true, opts: [['Pequena', .8], ['Média', 1], ['Grande', 1.35]].map(([n, v]) => [n, captionSize === v, () => { captionSize = v; $('player-caption').style.setProperty('--cap', v); }]) },
            { title: 'Atraso', line: true, opts: [['−0,5 s', false, delay(captionDelay - .5)], [shown, true, delay(0)], ['+0,5 s', false, delay(captionDelay + .5)]] });
    }
    if (canSearch) groups.push({ button: 'Buscar legendas na internet', go: searchSubs }, { button: 'Abrir arquivo de legenda', go: openSubFile });
    return [...groups, ...note];
}

// ---------- Configuração da conta ----------
async function openConfig() {
    $('subs-message').textContent = $('tmdb-message').textContent = ''; $('tmdb-key').placeholder = TMDB_API_KEY ? 'Chave salva' : 'Chave do TMDB'; $('subs-key').value = $('subs-pass').value = '';
    configModal.classList.remove('hidden');
    if (!window.electronAPI?.subs) return;
    const st = (await electronAPI.subs.status()).data || {};
    $('subs-key').placeholder = st.hasKey ? 'Chave salva' : 'Chave de API';
    $('subs-user').value = st.user || '';
    $('subs-pass').placeholder = st.user ? 'Senha salva' : 'Senha (opcional)';
}
function closeConfig() { configModal.classList.add('hidden'); if (playerOpen()) renderPanel(); }
function setupSubs() {
    $('subs-save').onclick = async () => {
        const msg = $('subs-message');
        msg.textContent = 'Conferindo…'; $('subs-save').disabled = true;
        const r = await electronAPI.subs.save({ key: $('subs-key').value, user: $('subs-user').value, pass: $('subs-pass').value });
        $('subs-save').disabled = false;
        if (!r.ok) { msg.textContent = subsError(r); return; }
        if (r.data.temporary) { msg.textContent = 'Funcionou, mas este sistema não guarda senhas com segurança. A chave vale até fechar o app.'; return; }
        closeConfig();
        if (playing() && !isLive()) { panelTab = 'Legenda'; openPanel(); searchSubs(); }
    };
    // O vídeo avisa o tempo só 4 vezes por segundo; a legenda precisa de mais precisão.
    setInterval(() => { if (playerOpen() && playing() && !videoPlayer.paused && (netSub || hls)) drawCaption(); }, 100);
}
