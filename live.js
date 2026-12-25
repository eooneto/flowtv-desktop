// Ao vivo: lista de canais em vidro, com o canal escolhido tocando atrás.
let liveSel = null, liveCat = 'todos', liveVersion = null, liveMuted = false, liveObserver = null, epgObserver = null, liveClock = null;
const previewing = () => playerModal.classList.contains('preview');

// ---------- Programação ----------
const epgCache = new Map(), epgWaiting = new Map();
let epgBusy = 0;
async function programsOf(channel, max = 6) {
    const id = channel.stream_id, hit = epgCache.get(id);
    if (hit && Date.now() - hit.at < 5 * 60000) return currentPrograms(hit.list);
    let list = [];
    try {
        list = ((await xtreamApi(`action=get_short_epg&limit=${max}&stream_id=${id}`)).epg_listings || []).map(p => ({
            title: decodeB64(p.title).trim(), text: decodeB64(p.description).trim(),
            start: Number(p.start_timestamp) * 1000 || 0, end: Number(p.stop_timestamp || p.end_timestamp) * 1000 || 0
        })).filter(p => p.title);
    } catch (e) {}
    epgCache.set(id, { at: Date.now(), list });
    return currentPrograms(list);
}
function currentPrograms(list) {
    const t = Date.now(), at = list.findIndex(p => p.start && p.start <= t && p.end > t);
    if (at > -1) return { now: list[at], next: list.slice(at + 1) };
    return { now: null, next: list.filter(p => p.start > t) };
}
const clock = ms => new Date(ms).toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit' });
const passed = p => Math.min(100, (Date.now() - p.start) / (p.end - p.start) * 100);
// Duas consultas por vez, só para as linhas que estão na tela, para não sobrecarregar o servidor da lista.
function pumpEpg() {
    while (epgBusy < 2 && epgWaiting.size) {
        const [row, group] = epgWaiting.entries().next().value;
        epgWaiting.delete(row); epgBusy++;
        programsOf(group.versions[0]).then(p => { if (row.isConnected) paintRow(row, group, p); }).finally(() => { epgBusy--; pumpEpg(); });
    }
}

// ---------- Tela ----------
function liveItems() {
    if (liveCat === 'favoritos') return favorites.filter(f => f.type === 'group').map(f => allLive.find(g => g.name === f.name)).filter(g => g && allowed(g));
    return liveCat === 'todos' ? allLive.filter(allowed) : categoriesOf('live').find(c => c.id === liveCat)?.items || [];
}
function showLive(group) {
    showScreen('live-screen');
    const all = allLive.filter(allowed);
    if (group) liveCat = categoriesOf('live').find(c => c.items.includes(group))?.id || 'todos';
    let items = liveItems();
    if (!items.length) { liveCat = 'todos'; items = all; }
    $('live-empty').classList.toggle('hidden', all.length > 0);
    ['live-panel', 'live-info'].forEach(id => $(id).classList.toggle('hidden', !all.length));
    if (!all.length) { $('live-empty').textContent = currentProfile?.isKids ? 'Sua lista não tem canais infantis.' : 'Sua lista não tem canais ao vivo.'; return; }
    const last = localStorage.getItem(getKey('canal'));
    const start = group || items.find(g => g.name === last) || items[0];
    renderLiveList(items, start);
    // Ao entrar na tela o canal começa sem som; ao escolher um canal, com som.
    selectChannel(start, null, !group);
    clearInterval(liveClock); liveClock = setInterval(refreshLive, 60000);
}
function closeLive() {
    clearInterval(liveClock); liveClock = null;
    liveObserver?.disconnect(); epgObserver?.disconnect(); epgWaiting.clear();
    if (previewing()) closeStream();
    liveSel = null;
}
function openLiveChannel(group) {
    clearTimeout(searchTimer); $('search-bar').value = ''; $('menu-pill').classList.remove('searching');
    activeNav = 'nav-live'; lastVisitedPage = { navId: 'nav-live' };
    document.querySelectorAll('.nav-link').forEach(l => l.classList.toggle('active', l.id === 'nav-live'));
    showLive(allLive.find(g => g.name === group.name) || group);
}
function pickLiveCategory() {
    const cats = categoriesOf('live'), favs = favorites.filter(f => f.type === 'group' && allowed(f)).length;
    openCategories('Canais', [{ id: 'todos', name: 'Todos', count: allLive.filter(allowed).length }, ...(favs ? [{ id: 'favoritos', name: 'Minha lista', count: favs }] : []), ...cats.map(c => ({ id: c.id, name: c.name, count: c.items.length }))], liveCat,
        id => { liveCat = id; const items = liveItems(); renderLiveList(items, liveSel); });
}
function renderLiveList(items, focus) {
    const box = $('live-list');
    liveObserver?.disconnect(); epgObserver?.disconnect(); epgWaiting.clear(); box.innerHTML = '';
    $('live-cat').innerHTML = `<span>${esc(liveCat === 'todos' ? 'Todos os canais' : liveCat === 'favoritos' ? 'Minha lista' : categoriesOf('live').find(c => c.id === liveCat)?.name || 'Canais')}</span>${ico('down')}`;
    epgObserver = new IntersectionObserver(es => {
        es.forEach(e => { if (e.isIntersecting) epgWaiting.set(e.target, e.target.group); else epgWaiting.delete(e.target); });
        setTimeout(pumpEpg, 300);
    }, { root: box });
    // Começa perto do canal escolhido, mesmo que ele esteja no meio de milhares.
    const at = Math.max(0, items.indexOf(focus) - 40);
    chunked(box, at ? [{ before: items.slice(0, at) }, ...items.slice(at)] : items, g => g.before ? earlierButton(items, g.before) : channelRow(g), 60, o => { liveObserver = o; }, box);
    [...box.children].find(r => r.group === focus)?.scrollIntoView({ block: 'center' });
}
function earlierButton(items, before) {
    const b = document.createElement('button');
    b.className = 'opt-action focusable'; b.textContent = `Mostrar os ${before.length.toLocaleString('pt-BR')} canais anteriores`;
    b.onclick = () => renderLiveList(items, before[0]);
    return b;
}
function channelRow(group) {
    const b = document.createElement('button');
    b.className = 'channel-row focusable' + (group === liveSel ? ' on' : ''); b.group = group;
    b.innerHTML = `${logoOf(group)}<span class="channel-text"><b>${esc(group.name)}</b></span>`;
    b.onclick = () => group === liveSel ? watchLive() : selectChannel(group);
    epgObserver.observe(b);
    return b;
}
const logoOf = g => `<span class="channel-logo"><i>${esc(g.name.charAt(0))}</i>${g.tvg?.logo ? `<img alt="" loading="lazy" src="${esc(g.tvg.logo)}" onload="this.previousElementSibling.remove()" onerror="this.remove()">` : ''}</span>`;
function paintRow(row, group, { now }) {
    row.querySelector('.channel-text').innerHTML = now ? `<small>${esc(group.name)}</small><b>${esc(now.title)}</b><span class="wide-bar"><i style="width:${passed(now)}%"></i></span>` : `<b>${esc(group.name)}</b>`;
}
function refreshLive() {
    if (!previewing()) return;
    document.querySelectorAll('.channel-row').forEach(r => { if (epgCache.has(r.group.versions[0].stream_id)) { const b = r.getBoundingClientRect(); if (b.bottom > 0 && b.top < innerHeight) epgWaiting.set(r, r.group); } });
    pumpEpg(); if (liveSel) paintLiveInfo();
}

// ---------- Canal escolhido ----------
function selectChannel(group, version = null, muted = false) {
    liveSel = group; liveVersion = version || group.versions[0]; liveMuted = muted;
    localStorage.setItem(getKey('canal'), group.name);
    document.querySelectorAll('.channel-row').forEach(r => r.classList.toggle('on', r.group === group));
    previewChannel(liveVersion);
    $('live-error').classList.add('hidden');
    paintLiveInfo(true);
}
function previewChannel(channel) {
    currentPlayingInfo = { item: channel, episodeList: [], currentIndex: -1 };
    playerModal.classList.add('preview'); playerModal.classList.remove('hidden', 'show-controls');
    videoPlayer.muted = liveMuted;
    openSource(channel, false); resetSubs(channel);
}
function watchLive() { if (liveVersion) playStream(liveVersion); }
// Volta da tela cheia para a lista sem parar o canal.
function backToLive() {
    const item = playing(), group = groupOf(item);
    playerModal.classList.add('preview'); playerModal.classList.remove('show-controls');
    if (videoPlayer.paused) videoPlayer.play().catch(() => {});
    liveMuted = videoPlayer.muted; liveSel = group; liveVersion = item;
    localStorage.setItem(getKey('canal'), group.name);
    if (!liveItems().includes(group)) liveCat = 'todos';
    renderLiveList(liveItems(), group); paintLiveInfo(true);
}
function liveError(text) {
    $('live-error').classList.toggle('hidden', !text);
    if (text) $('live-error').firstElementChild.textContent = text;
}
async function paintLiveInfo(reset = false) {
    const group = liveSel, version = liveVersion;
    if (reset) {
        $('live-kicker').textContent = 'Ao vivo'; $('live-title').textContent = group.name;
        $('live-text').textContent = ''; $('live-next').innerHTML = '';
        $('live-fav').dataset.fav = storeItemData(group); paintFav($('live-fav'));
        const box = $('live-versions'); box.innerHTML = '';
        box.classList.toggle('hidden', group.versions.length < 2);
        group.versions.forEach((v, i) => {
            const b = document.createElement('button');
            b.className = 'focusable' + (v === version ? ' on' : ''); b.textContent = versionLabel(group, v, i);
            b.onclick = () => selectChannel(group, v, videoPlayer.muted);
            box.appendChild(b);
        });
        paintMute();
    }
    const { now, next } = await programsOf(group.versions[0]);
    if (liveSel !== group) return;
    $('live-kicker').textContent = now ? `Ao vivo no ${group.name}, ${clock(now.start)} às ${clock(now.end)}` : 'Ao vivo';
    $('live-title').textContent = now ? now.title : group.name;
    $('live-text').textContent = now?.text || '';
    $('live-next').innerHTML = next.slice(0, 3).map(p => `<li><time>${clock(p.start)}</time><span>${esc(p.title)}</span></li>`).join('');
}
function versionLabel(group, v, i) {
    const n = v.name.toUpperCase().replace(group.name.toUpperCase(), '').replace(/[-|:[\]()]/g, ' ').replace(/\s+/g, ' ').trim();
    return n || (i ? `Opção ${i + 1}` : 'Padrão');
}
function paintMute() {
    const off = videoPlayer.muted || !videoPlayer.volume;
    $('live-mute').innerHTML = ico(off ? 'mute' : 'vol') + (off ? 'Ativar som' : '');
    $('live-mute').classList.toggle('round', !off); $('live-mute').setAttribute('aria-label', off ? 'Ativar som' : 'Tirar o som');
}
function setupLive() {
    $('live-cat').onclick = pickLiveCategory;
    $('live-full').innerHTML = ico('full') + 'Tela cheia'; $('live-full').onclick = watchLive;
    $('live-fav').onclick = e => toggleFavorite(e.currentTarget.dataset.fav);
    $('live-mute').onclick = () => { liveMuted = !(videoPlayer.muted || !videoPlayer.volume); if (!videoPlayer.volume) videoPlayer.volume = 1; videoPlayer.muted = liveMuted; };
    $('live-error').lastElementChild.onclick = () => { if (playing()) { liveError(''); openSource(playing(), false); } };
    videoPlayer.addEventListener('volumechange', paintMute);
}
