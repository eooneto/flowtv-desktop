// Tela de início: destaque, fileiras e a capa que vira tela.
const ICONS = {
    search: 'M10.5 4a6.5 6.5 0 1 0 0 13 6.5 6.5 0 0 0 0-13zM15.5 15.5L21 21', back: 'M19 12H5M11 6l-6 6 6 6',
    vol: 'M4 9v6h4l5 4V5L8 9zM16.5 9a4 4 0 0 1 0 6M19 6.5a8 8 0 0 1 0 11', mute: 'M4 9v6h4l5 4V5L8 9zM17 9.5l5 5M22 9.5l-5 5',
    full: 'M4 9V4h5M15 4h5v5M20 15v5h-5M9 20H4v-5', small: 'M9 4v5H4M20 9h-5V4M15 20v-5h5M4 15h5v5',
    rew: 'M4 12a8 8 0 1 0 3-6.200M7 2v4h4', fwd: 'M20 12a8 8 0 1 1-3-6.200M17 2v4h-4', down: 'M6 9l6 6 6-6', close: 'M6 6l12 12M18 6L6 18', plus: 'M12 5v14M5 12h14', check: 'M5 12l5 5 9-10',
    tune: 'M4 7h10M18 7h2M4 17h2M10 17h10M14 5v4M6 15v4', pip: 'M3 5h18v14H3zM12 12h6v4h-6z',
    next: 'M5 5l10 7-10 7zM19 5v14', prev: 'M19 5L9 12l10 7zM5 5v14', play: 'M6 3l15 9-15 9z', pause: 'M5 3h5v18H5zM14 3h5v18h-5z'
};
const ico = name => `<svg class="ico${name === 'play' || name === 'pause' ? ' solid' : ''}" viewBox="0 0 24 24" aria-hidden="true"><path d="${ICONS[name]}"/></svg>`;
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const calmMotion = matchMedia('(prefers-reduced-motion: reduce)');

// ---------- Perfil infantil ----------
const KIDS_WORDS = ['infantil', 'kids', 'criança', 'crianca', 'desenho', 'animação', 'animacao', 'animation', 'cartoon'];
const isKidsCategory = c => {
    const n = String(c?.category_name || '').toLowerCase();
    return KIDS_WORDS.some(k => n.includes(k)) && !/adult|xxx|\+\s*18|18\s*\+/.test(n);
};
const kidsIdCache = new WeakMap();
function kidsIds(cats) {
    if (!kidsIdCache.has(cats)) kidsIdCache.set(cats, new Set(cats.filter(isKidsCategory).map(c => String(c.category_id))));
    return kidsIdCache.get(cats);
}
function allowed(item) {
    if (!currentProfile?.isKids) return true;
    const base = item.type === 'episode' ? item.series : item;
    if (!base) return false;
    const cats = base.type === 'series' ? seriesCategories : base.type === 'movie' ? movieCategories : liveCategories;
    return kidsIds(cats).has(String(base.category_id));
}

// ---------- Continuar assistindo ----------
function progressOf(item) {
    const id = getStableItemId(item);
    const e = continueWatching.find(c => c?.item && getStableItemId(c.item) === id);
    const p = e?.progress;
    return p && p.currentTime > 10 && p.duration > 0 && p.currentTime < p.duration * 0.95 ? p : null;
}
// Um cartão por série, sempre com o episódio mais recente.
function currentlyWatching() {
    const seen = new Set();
    return continueWatching.filter(e => {
        if (!e?.item?.name || !allowed(e.item)) return false;
        const id = getStableItemId(e.item.series || e.item);
        if (seen.has(id)) return false;
        seen.add(id);
        return !!progressOf(e.item);
    });
}
const lastEpisodeOf = series => {
    const id = getStableItemId(series);
    return continueWatching.find(e => e?.item?.series && getStableItemId(e.item.series) === id && progressOf(e.item))?.item || null;
};
const episodeTag = ep => [ep.season ? `T${ep.season}` : '', ep.episode_num ? `episódio ${ep.episode_num}` : ''].filter(Boolean).join(', ') || ep.name;
function resumeLabel(item) {
    if (item.type === 'series') { const ep = lastEpisodeOf(item); return ep ? `Continuar ${episodeTag(ep)}` : 'Assistir'; }
    return progressOf(item) ? 'Continuar' : 'Assistir';
}
function remaining(p) {
    const min = Math.max(1, Math.round((p.duration - p.currentTime) / 60));
    return min < 60 ? `Faltam ${min} min` : `Faltam ${Math.floor(min / 60)}h${String(min % 60).padStart(2, '0')}`;
}
// Episódios e filmes vistos até o fim. "Continuar" guarda só os 20 últimos.
const seenIds = () => { try { return JSON.parse(localStorage.getItem(getKey('vistos')) || '[]'); } catch (e) { return []; } };
const isSeen = item => seenIds().includes(getStableItemId(item));
function markSeen(item) {
    const id = getStableItemId(item), ids = seenIds();
    if (id && !ids.includes(id)) localStorage.setItem(getKey('vistos'), JSON.stringify([...ids, id].slice(-3000)));
}

// ---------- Minha lista ----------
function paintFav(b) {
    const on = isFav(b.dataset.fav);
    b.innerHTML = ico(on ? 'check' : 'plus'); b.classList.toggle('is-fav', on);
    b.setAttribute('aria-label', on ? 'Tirar da Minha lista' : 'Pôr na Minha lista');
}
function toggleFavorite(id) {
    const item = getItemData(id);
    if (!item || !currentProfile) return;
    favorites = isFav(id) ? favorites.filter(f => getStableItemId(f) !== id) : [item, ...favorites].slice(0, 200);
    localStorage.setItem(getKey('fav'), JSON.stringify(favorites));
    document.querySelectorAll('[data-fav]').forEach(b => { if (b.dataset.fav === id) paintFav(b); });
}

function resumeItem(item) { playStream(item, [], -1, true); }

// ---------- Imagem de fundo (TMDB) ----------
const artCache = new Map(Object.entries(JSON.parse(localStorage.getItem('tmdbArt') || '{}')));
async function backdropOf(item) {
    const base = item.series || item;
    if (base.backdrop_path) return base.backdrop_path;
    const title = cleanTitleForMatching(base.name);
    if (!title || base.type === 'live' || base.type === 'group') return null;
    const kind = base.type === 'series' ? 'tv' : 'movie', key = `${kind}:${title}`;
    if (artCache.has(key)) return artCache.get(key);
    try {
        const year = String(base.name).match(/\((\d{4})\)/)?.[1];
        const y = year ? `&${kind === 'tv' ? 'first_air_date_year' : 'year'}=${year}` : '';
        const r = await fetch(`https://api.themoviedb.org/3/search/${kind}?api_key=${TMDB_API_KEY}&language=pt-BR&query=${encodeURIComponent(title)}${y}`);
        const path = (await r.json()).results?.find(x => x.backdrop_path)?.backdrop_path || null;
        if (path) {
            artCache.set(key, path);
            if (artCache.size > 300) artCache.delete(artCache.keys().next().value);
            try { localStorage.setItem('tmdbArt', JSON.stringify(Object.fromEntries(artCache))); } catch (e) {}
        }
        return path;
    } catch (e) { return null; }
}
const tmdbImg = (path, size) => `https://image.tmdb.org/t/p/${size}${path}`;
const posterOf = item => { const b = item.series || item; return b.poster_path ? tmdbImg(b.poster_path, 'w500') : (b.tvg?.logo || FALLBACK_POSTER); };
function setImg(img, src) { img.onerror = () => { img.onerror = null; img.src = FALLBACK_POSTER; }; img.src = src; }
async function wideArt(img, item) {
    const path = await backdropOf(item);
    setImg(img, path ? tmdbImg(path, 'w780') : posterOf(item));
}

// ---------- Fileiras ----------
function buildHomeScreen() {
    lastVisitedPage = { navId: 'nav-home' };
    const hs = $('home-screen');
    showScreen('home-screen');
    hs.innerHTML = '';
    startHeroCarousel();
    const popM = availablePopularMovies.filter(allowed), popS = availablePopularSeries.filter(allowed);
    addRow(hs, 'Continuar assistindo', currentlyWatching(), true);
    addRow(hs, 'Minha lista', favorites.filter(allowed));
    addRow(hs, `Para ${currentProfile.name}`, genRecs());
    addRow(hs, 'Filmes em alta', popM);
    addRow(hs, 'Séries em alta', popS);
    // Sem nada do TMDB (ou perfil infantil sem populares), ainda mostra o catálogo.
    if (!popM.length) addRow(hs, 'Filmes', firstAllowed(allMovies, 30));
    if (!popS.length) addRow(hs, 'Séries', firstAllowed(allSeries, 30));
    if (!hs.children.length) hs.innerHTML = `<p class="text-center py-20" style="font-size:18px">${currentProfile.isKids ? 'Sua lista não tem uma categoria infantil.' : 'Sua lista ainda não tem filmes nem séries.'}</p>`;
}
function firstAllowed(list, n) {
    const out = [];
    for (const i of list) { if (allowed(i)) out.push(i); if (out.length === n) break; }
    return out;
}
function addRow(parent, title, items, watching = false, seeAll = null) {
    if (items.length) parent.appendChild(rowOf(title, items, watching, seeAll));
}
function rowOf(title, items, watching = false, seeAll = null, make = watching ? watchingCard : createCard) {
    const block = document.createElement('section');
    block.className = 'row-block';
    block.innerHTML = `<div class="row-head"><h2 class="section-title">${esc(title)}</h2>${seeAll ? '<button class="see-all focusable">Ver tudo</button>' : ''}</div><div class="content-row-container"><button class="scroll-arrow left" aria-label="Voltar">‹</button><div class="content-row"></div><button class="scroll-arrow right" aria-label="Avançar">›</button></div>`;
    const row = block.querySelector('.content-row');
    const slide = dir => row.scrollBy({ left: dir * row.clientWidth * 0.8, behavior: 'smooth' });
    block.querySelector('.left').onclick = () => slide(-1);
    block.querySelector('.right').onclick = () => slide(1);
    if (seeAll) block.querySelector('.see-all').onclick = seeAll;
    block.onmouseenter = () => block.classList.toggle('fits', row.scrollWidth <= row.clientWidth + 1);
    items.forEach(i => row.appendChild(make(i)));
    return block;
}
function watchingCard({ item, progress }) {
    const c = document.createElement('div'), base = item.series || item;
    c.className = 'content-card wide';
    const sub = item.type === 'episode' ? `${episodeTag(item)}, f${remaining(progress).slice(1)}` : remaining(progress);
    c.innerHTML = `<img alt=""><button class="quick-play" aria-label="Continuar agora">${ico('play')}</button><div class="wide-info"><b>${esc(base.title || base.name)}</b><small>${esc(sub)}</small><span class="wide-bar"><i style="width:${progress.currentTime / progress.duration * 100}%"></i></span></div>`;
    wideArt(c.querySelector('img'), item);
    c.onclick = () => openFromCard(c, base);
    c.querySelector('.quick-play').onclick = e => { e.stopPropagation(); resumeItem(item); };
    return c;
}
function createCard(item) {
    const id = storeItemData(item), name = item.title || item.name, channel = item.type === 'group';
    const c = document.createElement('div');
    c.className = 'content-card' + (channel ? ' channel' : ''); c.dataset.itemId = id;
    c.innerHTML = `${channel ? logoOf(item) : '<div class="card-art"><img alt="" loading="lazy"></div>'}<button class="card-fav" tabindex="-1"></button><h3>${esc(name)}</h3>`;
    if (!channel) setImg(c.querySelector('img'), posterOf(item));
    const f = c.querySelector('.card-fav');
    f.dataset.fav = id; paintFav(f);
    f.onclick = e => { e.stopPropagation(); toggleFavorite(id); };
    c.onclick = () => openFromCard(c, item);
    return c;
}

// ---------- Capa que vira tela ----------
let expandedCard = null;
const FULL_BOX = { left: 0, top: 0, width: innerWidth, height: innerHeight };
const boxOf = el => { const r = el.getBoundingClientRect(); return { left: r.left, top: r.top, width: r.width, height: r.height }; };
function animateCover(src, from, to, radiusFrom, radiusTo) {
    $('expander')?.remove();
    const d = document.createElement('div'); d.id = 'expander';
    const img = document.createElement('img'); img.src = src; img.alt = ''; d.appendChild(img);
    document.body.appendChild(d);
    const px = b => ({ left: b.left + 'px', top: b.top + 'px', width: b.width + 'px', height: b.height + 'px' });
    const a = d.animate([{ ...px(from), borderRadius: radiusFrom }, { ...px(to), borderRadius: radiusTo }], { duration: 440, easing: 'cubic-bezier(.2,.9,.25,1)', fill: 'forwards' });
    return a.finished.then(() => d, () => d);
}
async function openFromCard(card, item) {
    if (item.type === 'group') { openLiveChannel(item); return; }
    const img = card.querySelector('img');
    if (calmMotion.matches || !img?.src) { expandedCard = null; showDetails(item); return; }
    expandedCard = card;
    FULL_BOX.width = innerWidth; FULL_BOX.height = innerHeight;
    const ready = showDetails(item);
    const d = await animateCover(img.src, boxOf(card), FULL_BOX, '16px', '0px');
    await Promise.race([ready, new Promise(r => setTimeout(r, 1500))]);
    await d.animate([{ opacity: 1 }, { opacity: 0 }], { duration: 260, fill: 'forwards' }).finished.catch(() => {});
    d.remove();
}
function closeDetailsModal(animate = true) {
    const card = expandedCard, open = !detailsModal.classList.contains('hidden');
    expandedCard = null;
    $('expander')?.remove();
    detailsModal.style.display = 'none'; detailsModal.classList.add('hidden');
    if (animate !== false && open && card?.isConnected && card.getClientRects().length && !calmMotion.matches) {
        FULL_BOX.width = innerWidth; FULL_BOX.height = innerHeight;
        animateCover(card.querySelector('img').src, FULL_BOX, boxOf(card), '0px', '16px').then(d => d.remove());
    }
}

// ---------- Destaque ----------
let heroItems = [], heroIdx = 0;
function stopHero() { clearInterval(heroInterval); heroInterval = null; }
function startHeroCarousel(kind = null) {
    stopHero();
    const seen = new Set();
    heroItems = [...featuredContent, ...availablePopularMovies, ...availablePopularSeries]
        .filter(i => { const id = getStableItemId(i); if (!i.backdrop_path || !allowed(i) || seen.has(id) || (kind && i.type !== kind)) return false; seen.add(id); return true; }).slice(0, 5);
    const has = heroItems.length > 0;
    $('hero-section').classList.toggle('hidden', !has);
    $('hero-section').classList.toggle('short', !!kind);
    const page = $(kind ? 'category-screen' : 'home-screen');
    page.classList.toggle('over-hero', has); page.classList.toggle('no-hero', !has);
    if (!has) return;
    $('hero-dots').innerHTML = '';
    if (heroItems.length > 1) heroItems.forEach((item, i) => {
        const b = document.createElement('button');
        b.className = 'hero-dot'; b.setAttribute('aria-label', `Mostrar ${item.title || item.name}`);
        b.onclick = () => { showHero(i); runHero(); };
        $('hero-dots').appendChild(b);
    });
    showHero(0); runHero();
}
function runHero() {
    stopHero();
    if (heroItems.length > 1) heroInterval = setInterval(() => { if (detailsModal.classList.contains('hidden')) showHero((heroIdx + 1) % heroItems.length); }, 10000);
}
function showHero(i) {
    heroIdx = i;
    const item = heroItems[i], id = storeItemData(item), [a, b] = document.querySelectorAll('.hero-art');
    const show = a.classList.contains('on') ? b : a, hide = show === a ? b : a;
    const url = tmdbImg(item.backdrop_path, 'w1280');
    show.onload = () => { if (heroIdx === i) { show.classList.add('on'); hide.classList.remove('on'); } };
    show.src = url;
    // Troca pela imagem em resolução máxima quando ela terminar de baixar.
    const big = new Image();
    big.onload = () => { if (heroIdx === i && show.src === url) show.src = big.src; };
    big.src = tmdbImg(item.backdrop_path, 'original');
    const year = (item.release_date || item.first_air_date || '').slice(0, 4);
    const genres = (item.genre_ids || []).map(getGenreName).filter(Boolean).slice(0, 2).join(', ').toLowerCase();
    const rating = item.vote_average ? `${Math.round(item.vote_average * 10)}% gostaram` : '';
    $('hero-content').innerHTML = `<h2 class="hero-title anim-fade-up">${esc(item.title || item.name)}</h2>
        <p class="hero-meta">${[item.type === 'series' ? 'Série' : '', year, genres, rating].filter(Boolean).join(', ')}</p>
        <p class="hero-desc line-clamp-2">${esc(item.overview)}</p>
        <div class="hero-actions"><button class="btn-primary pill" id="hero-play">${ico('play')}${esc(resumeLabel(item))}</button><button class="btn-glass pill" id="hero-info">Detalhes</button><button class="btn-glass pill round" id="hero-fav"></button></div>`;
    $('hero-play').onclick = () => item.type === 'series' ? watchSeries(item) : resumeItem(item);
    $('hero-info').onclick = () => { expandedCard = null; showDetails(item); };
    const f = $('hero-fav'); f.dataset.fav = id; paintFav(f); f.onclick = () => toggleFavorite(id);
    document.querySelectorAll('.hero-dot').forEach((d, n) => d.classList.toggle('active', n === i));
}
async function watchSeries(series) {
    const last = lastEpisodeOf(series);
    if (last) { resumeItem(last); return; }
    loadingOverlay.classList.add('show');
    const eps = await loadEpisodes(series);
    loadingOverlay.classList.remove('show');
    if (eps.length) playStream(eps[0], eps, 0, true); else if (detailsModal.classList.contains('hidden')) showDetails(series);
}

// ---------- Topo ----------
function setupHome() {
    const main = $('main-scroll'), pill = $('menu-pill'), menu = $('profile-menu'), bar = $('search-bar');
    main.addEventListener('scroll', () => mainApp.classList.toggle('scrolled', main.scrollTop > 90), { passive: true });
    $('hero-section').addEventListener('mousemove', e => {
        if (calmMotion.matches) return;
        const x = (0.5 - e.clientX / innerWidth) * 2.4, y = (0.5 - e.clientY / innerHeight) * 2.4;
        document.querySelectorAll('.hero-art').forEach(i => { i.style.transform = `translate(${x.toFixed(2)}%,${y.toFixed(2)}%)`; });
    });
    $('search-toggle').innerHTML = ico('search');
    $('search-toggle').onclick = () => {
        const open = pill.classList.toggle('searching');
        if (open) bar.focus(); else if (bar.value) { bar.value = ''; runSearch(); }
    };
    bar.addEventListener('keydown', e => { if (e.key === 'Escape') { e.stopPropagation(); bar.blur(); $('search-toggle').click(); } });
    $('profile-btn').onclick = e => { e.stopPropagation(); menu.classList.toggle('hidden'); };
    document.addEventListener('click', () => menu.classList.add('hidden'));
}
