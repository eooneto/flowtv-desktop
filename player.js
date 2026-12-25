// Player: controles, painel de opções, episódios e canais.
let panelTab = null, playSpeed = 1, videoFit = 'contain', sleepAt = 0, sleepAtEnd = false, sleepTimer = null;
let captionSize = 1, captionDelay = 0;
const episodeCache = new Map(), seriesInfo = new Map();

const playing = () => currentPlayingInfo?.item;
const isLive = () => playing()?.type === 'live';
const groupOf = ch => allLive.find(g => g.versions.some(v => v.stream_id === ch.stream_id));
const playerOpen = () => !playerModal.classList.contains('hidden') && !playerModal.classList.contains('preview');

function formatTime(s) {
    if (!Number.isFinite(s)) return '0:00';
    const h = Math.floor(s / 3600), m = Math.floor(s / 60) % 60, p = n => String(n).padStart(2, '0');
    return (h ? `${h}:${p(m)}` : m) + ':' + p(Math.floor(s) % 60);
}
function decodeB64(s) {
    try { return new TextDecoder().decode(Uint8Array.from(atob(s || ''), c => c.charCodeAt(0))); } catch (e) { return s || ''; }
}
const xtreamApi = async query => {
    if (xtreamCredentials.m3u) throw new Error('Lista M3U não tem consulta');
    const { user, pass, serverUrl } = xtreamCredentials;
    const r = await fetch(`${serverUrl}/player_api.php?username=${user}&password=${pass}&${query}`);
    if (!r.ok) throw new Error('HTTP ' + r.status);
    return r.json();
};

// ---------- Episódios ----------
// As listas mandam "Série - S01E03 - Nome"; fica só o nome.
const episodeTitle = x => String(x.title || '').replace(/^.*S\d+\s*E\d+[\s:.\-–]*/i, '').trim() || `Episódio ${x.episode_num}`;
function shortDuration(d) {
    const m = /^(\d+):(\d+):\d+$/.exec(d || ''); if (!m) return '';
    return +m[1] ? `${+m[1]}h${m[2]}` : `${+m[2]} min`;
}
async function loadEpisodes(series) {
    if (episodeCache.has(series.series_id)) return episodeCache.get(series.series_id);
    let info;
    try { info = await xtreamApi(`action=get_series_info&series_id=${series.series_id}`); } catch (e) { return []; }
    seriesInfo.set(series.series_id, info.info || {});
    const { user, pass, serverUrl } = xtreamCredentials, out = [];
    Object.keys(info.episodes || {}).sort((a, b) => a - b).forEach(season => Object.values(info.episodes[season] || {}).forEach(x => {
        out.push({ ...x, season, series, type: 'episode', name: `${x.episode_num}. ${episodeTitle(x)}`, url: `${serverUrl}/series/${user}/${pass}/${x.id}.${x.container_extension}` });
    }));
    if (out.length) episodeCache.set(series.series_id, out);
    return out;
}
// Completa a lista com todas as temporadas, mesmo quando o episódio veio de "Continuar assistindo".
async function fillEpisodeList(item) {
    if (item.type !== 'episode' || !item.series) return;
    const all = await loadEpisodes(item.series);
    if (playing() !== item) return;
    const index = all.findIndex(e => String(e.id) === String(item.id));
    if (index < 0) return;
    const names = new Map(currentPlayingInfo.episodeList.map(e => [String(e.id), e.name]));
    currentPlayingInfo.episodeList = all.map(e => names.has(String(e.id)) ? { ...e, name: names.get(String(e.id)) } : e);
    currentPlayingInfo.currentIndex = index;
    renderPlayerInfo(); renderPanel();
}

// ---------- Abrir e fechar ----------
function playStream(item, epList = [], curIdx = -1, resume = true) {
    if (item.type === 'series' || item.type === 'group') { showDetails(item); return; }
    if (!playerOpen()) { setSpeed(1); setSleep(0); setFit('contain'); panelTab = null; }
    saveProgressNow();
    // Canal que já toca atrás da lista: só cresce, sem abrir outra conexão.
    const same = previewing() && playing() === item && $('live-error').classList.contains('hidden');
    if (previewing()) { videoPlayer.muted = false; if (!videoPlayer.volume) videoPlayer.volume = 1; }
    currentPlayingInfo = { item, episodeList: epList, currentIndex: curIdx };
    stopHero(); closeDetailsModal(false); $('person-credits-modal').classList.add('hidden');
    playerModal.classList.remove('hidden', 'preview');
    if (!same) { openSource(item, resume); resetSubs(item); }
    renderPlayerInfo(); renderPanel(); handlePlayerMouseMove();
    fillEpisodeList(item);
    clearInterval(saveProgressInterval);
    saveProgressInterval = setInterval(() => { if (!videoPlayer.paused) saveProgressNow(); }, 5000);
}
function saveProgressNow() {
    const item = playing();
    if (item && item.type !== 'live' && Number.isFinite(videoPlayer.duration) && videoPlayer.currentTime > 0) saveCW(item, videoPlayer.currentTime, videoPlayer.duration);
}
function openSource(item, resume) {
    showPlayerError(''); setBusy(true);
    if (hls) { hls.destroy(); hls = null; }
    [...videoPlayer.textTracks].forEach(t => { t.mode = 'disabled'; });
    $('player-caption').textContent = '';
    $('progress-slider').value = 0; $('time-current').textContent = $('time-total').textContent = '0:00';
    videoPlayer.onloadedmetadata = () => {
        const p = resume && progressOf(item);
        if (p) videoPlayer.currentTime = p.currentTime;
        videoPlayer.playbackRate = isLive() ? 1 : playSpeed;
        videoPlayer.play().catch(() => {});
        renderPanel();
    };
    let counted = false;
    videoPlayer.onplaying = () => {
        setBusy(false); showPlayerError('');
        if (!counted) { counted = true; setTimeout(() => { if (playing() === item && !videoPlayer.paused) saveWH(item); }, 10000); }
    };
    if ((item.type === 'live' || /\.m3u8|\.ts$/.test(item.url)) && window.Hls?.isSupported()) {
        // Sem o worker do hls.js: neste Electron ele às vezes trava o app inteiro ao abrir um canal.
        const h = hls = new Hls({ enableWorker: false, manifestLoadingTimeOut: 20000, levelLoadingTimeOut: 20000, fragLoadingTimeOut: 30000 });
        h.subtitleDisplay = false;
        h.on(Hls.Events.ERROR, (ev, data) => {
            if (!data.fatal) return;
            if (data.type === Hls.ErrorTypes.MEDIA_ERROR) h.recoverMediaError();
            else if (data.type === Hls.ErrorTypes.NETWORK_ERROR && !/manifest/i.test(data.details)) h.startLoad();
            else { h.destroy(); if (hls === h) { hls = null; showPlayerError(isLive() ? 'Este canal não respondeu.' : 'O servidor não entregou este vídeo.'); } }
        });
        ['MANIFEST_PARSED', 'AUDIO_TRACKS_UPDATED', 'SUBTITLE_TRACKS_UPDATED'].forEach(e => h.on(Hls.Events[e], renderPanel));
        h.loadSource(item.url); h.attachMedia(videoPlayer);
    } else videoPlayer.src = item.url;
}
// Para tudo e solta a conexão com o servidor.
function closeStream() {
    saveProgressNow();
    currentPlayingInfo = null;
    clearInterval(saveProgressInterval); saveProgressInterval = null;
    setSleep(0); closePanel(); setBusy(false); showPlayerError('');
    if (hls) { hls.destroy(); hls = null; }
    videoPlayer.pause(); videoPlayer.removeAttribute('src'); videoPlayer.load(); videoPlayer.muted = false;
    if (document.pictureInPictureElement) document.exitPictureInPicture().catch(() => {});
    playerModal.classList.add('hidden'); playerModal.classList.remove('preview');
}
function stopStream() {
    if (fullForVideo) setFull(false);
    if (isLive() && lastVisitedPage.navId === 'nav-live') { clearInterval(saveProgressInterval); setSleep(0); closePanel(); backToLive(); return; }
    closeStream();
    // Filmes, Séries e busca continuam onde estavam; o início atualiza "Continuar assistindo".
    if (lastVisitedPage.navId === 'nav-home') { const at = $('main-scroll').scrollTop; buildHomeScreen(); $('main-scroll').scrollTop = at; }
}
function setBusy(on) { $('player-spinner').classList.toggle('hidden', !on); }
function showPlayerError(text) {
    if (previewing()) { setBusy(false); $('player-error-message').classList.add('hidden'); liveError(text); return; }
    const box = $('player-error-message');
    box.classList.toggle('hidden', !text);
    if (!text) return;
    setBusy(false); playerModal.classList.add('show-controls');
    box.innerHTML = `<div>${esc(text)}</div><button class="btn-primary">Tentar de novo</button>`;
    box.querySelector('button').onclick = () => { const i = playing(); if (i) openSource(i, true); };
}

// ---------- Próximo e canais ----------
const hasNextEpisode = () => { const c = currentPlayingInfo; return !!c && c.currentIndex > -1 && c.currentIndex < c.episodeList.length - 1; };
function playNextEpisode() {
    if (!hasNextEpisode()) return;
    const { episodeList, currentIndex } = currentPlayingInfo;
    playStream(episodeList[currentIndex + 1], episodeList, currentIndex + 1, false);
}
function channelList() {
    const cur = groupOf(playing());
    return allLive.filter(g => cur && String(g.category_id) === String(cur.category_id) && allowed(g));
}
function changeChannel(dir) {
    const list = channelList(), i = list.indexOf(groupOf(playing()));
    if (list.length > 1) playStream(list[(i + dir + list.length) % list.length].versions[0]);
}

// ---------- Textos sobre o vídeo ----------
function renderPlayerInfo() {
    const item = playing(); if (!item) return;
    const live = isLive(), ep = item.type === 'episode';
    $('player-kicker').textContent = live ? 'Ao vivo' : 'Você está assistindo';
    $('player-kicker').classList.toggle('live', live);
    $('player-title').textContent = live ? (groupOf(item)?.name || item.name) : ep ? (item.series?.title || item.series?.name || item.name) : (item.title || item.name).replace(/\s*\(\d{4}\)\s*$/, '');
    const cat = movieCategories.find(c => String(c.category_id) === String(item.category_id))?.category_name;
    $('player-sub').textContent = live ? '' : ep ? [item.season ? `T${item.season}` : '', item.name].filter(Boolean).join(', episódio ') : [(item.release_date || '').slice(0, 4) || /\((\d{4})\)\s*$/.exec(item.name)?.[1], cat].filter(Boolean).join(', ');
    $('player-time').classList.toggle('hidden', live);
    ['seek-backward-btn', 'seek-forward-btn'].forEach(id => $(id).classList.toggle('hidden', live));
    const zap = live && channelList().length > 1;
    $('prev-channel-btn').classList.toggle('hidden', !zap);
    nextEpisodeBtn.classList.toggle('hidden', !(zap || hasNextEpisode()));
    nextEpisodeBtn.setAttribute('aria-label', live ? 'Próximo canal' : 'Próximo episódio');
    renderNext(item);
    if (live) showNowPlaying(item);
}
function renderNext(item) {
    const box = $('player-next'), { episodeList, currentIndex } = currentPlayingInfo;
    let list = [], title = 'A seguir';
    if (item.type === 'episode') list = currentIndex > -1 ? episodeList.slice(currentIndex + 1, currentIndex + 3).map((e, n) => ({ item: e, name: e.name, sub: e.season !== item.season ? `Temporada ${e.season}` : shortDuration(e.info?.duration), go: () => playStream(e, episodeList, currentIndex + 1 + n, true) })) : [];
    else if (item.type === 'movie') {
        title = 'Veja também';
        const same = allMovies.filter(m => String(m.category_id) === String(item.category_id) && allowed(m));
        const at = same.findIndex(m => m.stream_id === item.stream_id);
        list = [1, 2].map(n => same[(at + n) % same.length]).filter((m, n, a) => m && m.stream_id !== item.stream_id && a.indexOf(m) === n).map(m => ({ item: m, name: m.name, sub: progressOf(m) ? remaining(progressOf(m)) : '', go: () => playStream(m) }));
    }
    box.innerHTML = list.length ? `<h2>${title}</h2>` : '';
    list.forEach(n => {
        const b = document.createElement('button'); b.className = 'next-item';
        b.innerHTML = `<img alt=""><span><b>${esc(n.name)}</b><small>${esc(n.sub)}</small></span>`;
        const still = n.item.type === 'episode' && n.item.info?.movie_image;
        if (still) setImg(b.querySelector('img'), still); else wideArt(b.querySelector('img'), n.item);
        b.onclick = n.go; box.appendChild(b);
    });
}
async function showNowPlaying(item) {
    try {
        const { now, next } = await programsOf(item);
        if (playing() !== item) return;
        $('player-sub').textContent = [now && `Agora: ${now.title}`, next[0] && `A seguir: ${next[0].title}`].filter(Boolean).join('. ');
    } catch (e) {}
}

// ---------- Painel de opções ----------
const trackName = (label, lang, i) => {
    if (label && !/handler|^(und|audio|track)\b/i.test(label)) return label;
    try { if (lang && lang !== 'und') { const n = new Intl.DisplayNames(['pt-BR'], { type: 'language' }).of(lang); return n.charAt(0).toUpperCase() + n.slice(1); } } catch (e) {}
    return `Faixa ${i + 1}`;
};
const captionTrack = () => [...videoPlayer.textTracks].find(t => t.mode !== 'disabled' && (t.kind === 'subtitles' || t.kind === 'captions'));
function setSpeed(v) { playSpeed = v; videoPlayer.playbackRate = v; paintStatus(); }
function setFit(v) { videoFit = v; videoPlayer.style.objectFit = v; }
function setSleep(min, atEnd = false) {
    clearTimeout(sleepTimer); sleepAt = min; sleepAtEnd = atEnd;
    if (min) sleepTimer = setTimeout(() => { sleepAt = 0; videoPlayer.pause(); paintStatus(); renderPanel(); }, min * 60000);
    paintStatus();
}
function paintStatus() {
    const timer = sleepAtEnd ? 'Para no fim' : sleepAt ? `Timer: ${sleepAt} min` : '';
    $('player-status').textContent = [playSpeed !== 1 && !isLive() ? String(playSpeed).replace('.', ',') + 'x' : '', timer].filter(Boolean).join(', ');
}
function panelTabs() {
    const item = playing(), tabs = {}; if (!item) return tabs;
    if (item.type === 'episode') tabs['Episódios'] = () => {
        const { episodeList, currentIndex } = currentPlayingInfo, bySeason = new Map();
        episodeList.forEach((e, i) => { if (!bySeason.has(e.season)) bySeason.set(e.season, []); bySeason.get(e.season).push([e.name, i === currentIndex, () => playStream(e, episodeList, i, true)]); });
        return bySeason.size ? [...bySeason].map(([s, opts]) => ({ title: s ? `Temporada ${s}` : 'Episódios', opts })) : [{ text: 'Carregando os episódios…' }];
    };
    if (isLive()) tabs['Canais'] = () => {
        const cur = groupOf(item), all = channelList(), at = Math.max(0, all.indexOf(cur) - 100);
        return [{ title: liveCategories.find(c => String(c.category_id) === String(cur?.category_id))?.category_name || 'Canais', opts: all.slice(at, at + 200).map(g => [g.name, g === cur, () => playStream(g.versions[0])]) }];
    };
    tabs['Áudio'] = () => {
        const native = videoPlayer.audioTracks;
        let opts = [];
        if (hls?.audioTracks.length > 1) opts = hls.audioTracks.map((t, i) => [trackName(t.name, t.lang, i), i === hls.audioTrack, () => { hls.audioTrack = i; }]);
        else if (!hls && native?.length > 1) opts = [...native].map((t, i) => [trackName(t.label, t.language, i), t.enabled, () => [...native].forEach(o => { o.enabled = o === t; })]);
        return [opts.length ? { title: 'Idioma', opts } : { text: 'Este vídeo tem só um áudio.' }];
    };
    tabs['Legenda'] = () => subtitleGroups(item);
    tabs['Imagem'] = () => {
        const groups = [], levels = hls?.levels || [], versions = isLive() ? groupOf(item)?.versions || [] : [];
        if (versions.length > 1) {
            const g = groupOf(item);
            groups.push({ title: 'Qualidade', opts: versions.map((v, i) => [versionLabel(g, v, i), v === item || v.stream_id === item.stream_id, () => playStream(v)]) });
        } else if (levels.length > 1) groups.push({ title: 'Qualidade', opts: [['Automática', hls.autoLevelEnabled, () => { hls.currentLevel = -1; }], ...levels.map((l, i) => [l.height ? `${l.height}p` : `${Math.round(l.bitrate / 1000)} kbps`, !hls.autoLevelEnabled && hls.loadLevel === i, () => { hls.currentLevel = i; }]).reverse()] });
        groups.push({ title: 'Ajuste', line: true, opts: [['Inteira', 'contain'], ['Preencher', 'cover']].map(([n, v]) => [n, videoFit === v, () => setFit(v)]) });
        return groups;
    };
    if (!isLive()) tabs['Velocidade'] = () => [{ title: 'Velocidade', opts: SPEED_OPTIONS.map(v => [String(v).replace('.', ',') + 'x', playSpeed === v, () => setSpeed(v)]) }];
    tabs['Timer'] = () => [{ title: 'Parar de tocar', opts: [
        ['Desligado', !sleepAt && !sleepAtEnd, () => setSleep(0)], ...[15, 30, 60].map(m => [m === 60 ? 'Em 1 hora' : `Em ${m} min`, sleepAt === m, () => setSleep(m)]),
        ...(isLive() ? [] : [[`No fim do ${item.type === 'episode' ? 'episódio' : 'filme'}`, sleepAtEnd, () => setSleep(0, true)]])] }];
    return tabs;
}
const panelOpen = () => !$('player-panel').classList.contains('hidden');
function openPanel() { playerModal.classList.add('panel-open'); $('player-panel').classList.remove('hidden'); $('player-options-btn').classList.add('on'); $('player-options-btn').setAttribute('aria-expanded', 'true'); renderPanel(true); handlePlayerMouseMove(); }
function closePanel() { playerModal.classList.remove('panel-open'); $('player-panel').classList.add('hidden'); $('player-options-btn').classList.remove('on'); $('player-options-btn').setAttribute('aria-expanded', 'false'); if (focusedElement?.closest('#player-panel')) setFocus($('player-options-btn')); handlePlayerMouseMove(); }
const togglePanel = () => panelOpen() ? closePanel() : openPanel();
function renderPanel(center = false) {
    if (!panelOpen() || !playing()) return;
    const tabs = panelTabs(), names = Object.keys(tabs), body = $('panel-body');
    const hadFocus = focusedElement?.closest('#player-panel') ? focusedElement.dataset.key : null, scroll = body.scrollTop;
    if (!names.includes(panelTab)) { panelTab = names[0]; center = true; }
    $('panel-tabs').innerHTML = ''; body.innerHTML = '';
    const button = (cls, key, label, on, go) => {
        const b = document.createElement('button');
        b.className = `${cls} panel-item${on ? ' on' : ''}`; b.dataset.key = key; b.textContent = label; b.title = label; b.setAttribute('aria-pressed', on); b.onclick = go;
        return b;
    };
    names.forEach(n => $('panel-tabs').appendChild(button('', 'tab:' + n, n, n === panelTab, () => { panelTab = n; renderPanel(true); })));
    tabs[panelTab]().forEach((g, gi) => {
        if (g.text) { const p = document.createElement('p'); p.textContent = g.text; p.style.paddingTop = '12px'; body.appendChild(p); return; }
        if (g.button) { const b = button('opt-action', `${panelTab}:${gi}`, g.button, false, () => { g.go(); renderPanel(); }); b.removeAttribute('aria-pressed'); body.appendChild(b); return; }
        const h = document.createElement('h3'), list = document.createElement('div');
        h.textContent = g.title; list.className = 'opt-list' + (g.line ? ' line' : '');
        g.opts.forEach(([label, on, go, sub], i) => {
            const b = button('opt', `${panelTab}:${gi}:${i}`, label, on, () => { go(); renderPanel(); });
            if (sub) { const small = document.createElement('small'); small.textContent = b.title = sub; b.appendChild(small); }
            list.appendChild(b);
        });
        body.append(h, list);
    });
    if (center === true) body.querySelector('.opt-list:not(.line) .opt.on')?.scrollIntoView({ block: 'center' }); else body.scrollTop = scroll;
    if (hadFocus) { const f = [...document.querySelectorAll('.panel-item')].find(b => b.dataset.key === hadFocus); if (f) setFocus(f); }
}

// ---------- Legenda na tela ----------
function drawCaption() {
    const track = captionTrack(), t = videoPlayer.currentTime - captionDelay;
    const text = netSub ? netSub.cues.filter(c => c.start <= t && c.end > t).map(c => c.text).join('\n') : hls && hls.subtitleTrack >= 0 && track?.cues ? [...track.cues].filter(c => c.startTime <= t && c.endTime > t).map(c => c.getCueAsHTML ? c.getCueAsHTML().textContent : c.text).join('\n') : '';
    if ($('player-caption').textContent !== text) $('player-caption').textContent = text;
}

// ---------- Controles ----------
function handleSeek(dir) {
    if (isLive() || !Number.isFinite(videoPlayer.duration)) return;
    videoPlayer.currentTime = Math.max(0, Math.min(videoPlayer.duration, videoPlayer.currentTime + (dir === 'forward' ? 10 : -10)));
    handlePlayerMouseMove();
}
function togglePlay() { if (videoPlayer.paused) videoPlayer.play().catch(() => {}); else videoPlayer.pause(); }
function setVolume(v) { videoPlayer.volume = Math.max(0, Math.min(1, v)); videoPlayer.muted = false; handlePlayerMouseMove(); }
// A tela cheia é da janela toda. Se foi ligada só para o vídeo, sai junto com ele.
let isFull = false, fullForVideo = false;
function setFull(on) { fullForVideo = false; window.electronAPI?.setFullscreen(on); }
function toggleFullscreen() { const on = !isFull; setFull(on); fullForVideo = on; }
function setupFullscreen() {
    const paint = on => {
        isFull = on; if (!on) fullForVideo = false;
        $('fullscreen-btn').innerHTML = ico(on ? 'small' : 'full'); $('fullscreen-btn').setAttribute('aria-label', on ? 'Sair da tela cheia' : 'Tela cheia');
        document.querySelectorAll('.screen-btn').forEach(b => { b.innerHTML = ico(on ? 'small' : 'full'); b.title = on ? 'Sair da tela cheia (F11)' : 'Tela cheia (F11)'; b.setAttribute('aria-label', on ? 'Sair da tela cheia' : 'Tela cheia'); });
    };
    document.querySelectorAll('.screen-btn').forEach(b => { b.onclick = () => setFull(!isFull); });
    addEventListener('keydown', e => { if (e.key === 'F11') { e.preventDefault(); e.stopPropagation(); if (!e.repeat) setFull(!isFull); } }, true);
    paint(false); window.electronAPI?.onFullscreen(paint); window.electronAPI?.isFullscreen().then(paint);
}
function handlePlayerMouseMove() {
    playerModal.classList.add('show-controls');
    clearTimeout(controlsTimeout);
    $('player-clock').textContent = new Date().toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit' });
    controlsTimeout = setTimeout(() => {
        if (!videoPlayer.paused && !panelOpen() && $('player-error-message').classList.contains('hidden')) playerModal.classList.remove('show-controls');
    }, 3500);
}
function handlePlayerKey(e) {
    const nav = { ArrowUp: 'up', ArrowDown: 'down', ArrowLeft: 'left', ArrowRight: 'right' }[e.key];
    if (panelOpen()) {
        if (nav) { e.preventDefault(); navigateFocus(nav); return; }
        if (e.key === 'Enter') { e.preventDefault(); activateFocused(); return; }
        if (e.key === 'Escape' || e.key === 'Backspace') { closePanel(); return; }
    }
    const act = {
        ArrowRight: () => isLive() ? changeChannel(1) : handleSeek('forward'), ArrowLeft: () => isLive() ? changeChannel(-1) : handleSeek('backward'),
        ArrowUp: () => setVolume(videoPlayer.volume + .1), ArrowDown: () => setVolume(videoPlayer.volume - .1),
        ' ': togglePlay, Enter: () => { openPanel(); const on = document.querySelector('#panel-tabs .on'); if (on) setFocus(on); }, m: () => { videoPlayer.muted = !videoPlayer.muted; }, f: toggleFullscreen, o: togglePanel, Escape: stopStream, Backspace: stopStream
    }[e.key.length === 1 ? e.key.toLowerCase() : e.key];
    if (act) { e.preventDefault(); act(); }
}
function setupPlayer() {
    const icons = { 'player-back-btn': 'back', 'seek-backward-btn': 'rew', 'seek-forward-btn': 'fwd', 'prev-channel-btn': 'prev', 'next-episode-btn': 'next', 'volume-btn': 'vol', 'pip-btn': 'pip', 'fullscreen-btn': 'full', 'play-pause-btn': 'play' };
    for (const id in icons) $(id).innerHTML = ico(icons[id]);
    $('player-options-btn').innerHTML = ico('tune') + 'Opções';
    $('player-back-btn').onclick = stopStream;
    $('play-pause-btn').onclick = togglePlay;
    $('seek-backward-btn').onclick = () => handleSeek('backward');
    $('seek-forward-btn').onclick = () => handleSeek('forward');
    nextEpisodeBtn.onclick = () => isLive() ? changeChannel(1) : playNextEpisode();
    $('prev-channel-btn').onclick = () => changeChannel(-1);
    $('player-options-btn').onclick = togglePanel;
    $('fullscreen-btn').onclick = toggleFullscreen;
    $('volume-btn').onclick = () => { videoPlayer.muted = !videoPlayer.muted; };
    $('volume-slider').oninput = e => setVolume(parseFloat(e.target.value));
    $('pip-btn').classList.toggle('hidden', !document.pictureInPictureEnabled);
    $('pip-btn').onclick = () => (document.pictureInPictureElement ? document.exitPictureInPicture() : videoPlayer.requestPictureInPicture()).catch(() => {});
    $('progress-slider').oninput = e => { if (Number.isFinite(videoPlayer.duration)) videoPlayer.currentTime = e.target.value / 1000 * videoPlayer.duration; };
    playerModal.addEventListener('mousemove', handlePlayerMouseMove);
    videoPlayer.onclick = () => panelOpen() ? closePanel() : togglePlay();
    setupFullscreen();
    videoPlayer.addEventListener('volumechange', () => { const off = videoPlayer.muted || !videoPlayer.volume; $('volume-btn').innerHTML = ico(off ? 'mute' : 'vol'); $('volume-slider').value = off ? 0 : videoPlayer.volume; });
    videoPlayer.addEventListener('timeupdate', () => {
        const { currentTime: t, duration: d } = videoPlayer;
        if (!Number.isFinite(d) || !d) return;
        $('progress-slider').value = t / d * 1000;
        $('time-current').textContent = formatTime(t); $('time-total').textContent = formatTime(d);
    });
    const paint = () => { $('play-pause-btn').innerHTML = ico(videoPlayer.paused ? 'play' : 'pause'); $('play-pause-btn').setAttribute('aria-label', videoPlayer.paused ? 'Reproduzir' : 'Pausar'); if (playerOpen()) handlePlayerMouseMove(); };
    videoPlayer.addEventListener('play', paint); videoPlayer.addEventListener('pause', paint);
    videoPlayer.addEventListener('waiting', () => setBusy(true));
    videoPlayer.addEventListener('seeked', () => { if (videoPlayer.readyState > 2) setBusy(false); });
    videoPlayer.addEventListener('error', () => {
        if (!playing() || hls) return;
        const code = videoPlayer.error?.code;
        showPlayerError(code === 2 ? 'A conexão com o vídeo caiu.' : code === 3 ? 'O vídeo travou neste ponto.' : 'O servidor não entregou este vídeo, ou o formato dele não abre no app.');
    });
    videoPlayer.onended = () => {
        saveProgressNow();
        if (sleepAtEnd) { setSleep(0); renderPanel(); } else if (hasNextEpisode()) playNextEpisode();
    };
}
