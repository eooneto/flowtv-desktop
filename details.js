// Ficha de filme e de série, elenco e trabalhos de uma pessoa.
let detailToken = 0;
const CLOSE_BTN = () => `<button id="close-details-btn" class="glass focusable" aria-label="Voltar">${ico('back')}</button>`;

// Procura na lista pelo título, sem percorrer tudo de novo a cada pergunta.
const titleIndexes = new WeakMap();
function findByTitle(list, title) {
    let index = titleIndexes.get(list);
    if (!index) {
        index = new Map();
        list.forEach(i => { const k = cleanTitleForMatching(i.name); if (k && !index.has(k)) index.set(k, i); });
        titleIndexes.set(list, index);
    }
    return index.get(cleanTitleForMatching(title)) || null;
}
const inMyList = (tmdb, kind) => {
    const f = findByTitle(kind === 'tv' ? allSeries : allMovies, tmdb.title || tmdb.name);
    return f && allowed(f) ? { ...f, ...tmdb, type: f.type, name: f.name } : null;
};

// ---------- TMDB ----------
async function tmdb(path, params = {}) {
    if (!TMDB_API_KEY) return null;
    const r = await fetch(`https://api.themoviedb.org/3/${path}?${new URLSearchParams({ api_key: TMDB_API_KEY, language: 'pt-BR', ...params })}`);
    return r.ok ? r.json() : null;
}
function similarity(a, b) {
    if (!a.length || !b.length) return 0;
    let row = Array.from({ length: a.length + 1 }, (_, i) => i);
    for (let j = 1; j <= b.length; j++) {
        const next = [j];
        for (let i = 1; i <= a.length; i++) next[i] = Math.min(next[i - 1] + 1, row[i] + 1, row[i - 1] + (a[i - 1] === b[j - 1] ? 0 : 1));
        row = next;
    }
    return 1 - row[a.length] / Math.max(a.length, b.length);
}
async function tmdbDetails(item) {
    const kind = item.type === 'series' ? 'tv' : 'movie', extra = { append_to_response: 'credits,recommendations,images', include_image_language: 'pt,en,null' };
    let id = item.id && (item.poster_path || item.backdrop_path || item.overview) ? item.id : null;
    if (!id) {
        const year = /\((\d{4})\)/.exec(item.name)?.[1], title = cleanTitleForMatching(item.name);
        const found = title && (await tmdb(`search/${kind}`, { query: title, ...(year ? { [kind === 'tv' ? 'first_air_date_year' : 'year']: year } : {}) }))?.results;
        if (!found?.length) return null;
        const score = r => Math.max(...[r.title, r.name, r.original_title, r.original_name].filter(Boolean).map(t => similarity(title, cleanTitleForMatching(t))));
        const best = found.map(r => [score(r), r]).reduce((a, b) => b[0] > a[0] ? b : a);
        // Melhor ficar sem ficha do que mostrar a de outro título.
        if (best[0] < .5) return null;
        id = best[1].id;
    }
    const det = await tmdb(`${kind}/${id}`, extra);
    if (det && !det.overview) det.overview = (await tmdb(`${kind}/${id}`, { language: 'en-US' }))?.overview || '';
    return det;
}
// Sem TMDB, usa o que a própria lista informa.
async function listDetails(item) {
    try {
        if (item.type === 'series') { await loadEpisodes(item); return seriesInfo.get(item.series_id) || {}; }
        return (await xtreamApi(`action=get_vod_info&vod_id=${item.stream_id}`)).info || {};
    } catch (e) { return {}; }
}

// ---------- Ficha ----------
async function showDetails(item) {
    if (item.type === 'group') { closeDetailsModal(false); openLiveChannel(item); return; }
    const token = ++detailToken, dc = $('details-modal-content'), id = storeItemData(item), series = item.type === 'series';
    detailsModal.classList.remove('hidden'); detailsModal.style.display = 'block';
    dc.innerHTML = `<div class="detail-back"><img alt="" class="hidden"><div class="hero-overlay"></div></div>${CLOSE_BTN()}
        <div class="detail-scroll"><section class="detail-first${series ? ' with-panel' : ''}">
            <div class="detail-info"><h1 class="hero-title">${esc((item.title || item.name).replace(/\s*\(\d{4}\)\s*$/, ''))}</h1><p class="hero-meta"></p><p class="hero-desc line-clamp-4"></p><div class="hero-actions"></div><p class="detail-cast"></p></div>
            ${series ? '<section id="episodes-panel" class="glass" aria-label="Episódios"><div id="season-tabs"></div><div id="episode-list"><div class="loader-ring"></div></div></section>' : '<img id="detail-poster" class="hidden" alt="">'}
        </section><div class="detail-more"></div></div>`;
    $('close-details-btn').onclick = closeDetailsModal;
    // Ao rolar, a primeira parte some e o fundo escurece, para nada passar por baixo do botão de voltar.
    const scroll = dc.querySelector('.detail-scroll');
    scroll.onscroll = () => {
        const n = Math.min(1, scroll.scrollTop / 240);
        dc.querySelector('.detail-first').style.opacity = n ? 1 - n : ''; dc.querySelector('.detail-back').style.opacity = 1 - n * .8;
    };
    paintDetailActions(item, id);
    const q = s => dc.querySelector(s), current = () => token === detailToken && !detailsModal.classList.contains('hidden');
    const tmdbReady = tmdbDetails(item).catch(() => null);
    if (series) fillEpisodes(item, tmdbReady, current);
    const det = await tmdbReady;
    if (!current()) return;
    if (det) { paintDetail(item, det, q); return; }
    const info = await listDetails(item);
    if (!current()) return;
    q('.hero-desc').textContent = info.plot || info.description || '';
    q('.hero-meta').textContent = [/\((\d{4})\)/.exec(item.name)?.[1] || String(info.releasedate || info.releaseDate || '').slice(0, 4), info.genre].filter(Boolean).join(', ');
    const back = [].concat(info.backdrop_path || [])[0];
    if (/^https?:/.test(back)) showBackdrop(q, back);
    else if (!series && item.tvg?.logo) { const p = $('detail-poster'); p.onload = () => p.classList.remove('hidden'); p.src = item.tvg.logo; }
}
function showBackdrop(q, url) { const i = q('.detail-back img'); i.onload = () => i.classList.remove('hidden'); i.src = url; }
function paintDetail(item, det, q) {
    const series = item.type === 'series', title = det.title || det.name || item.name;
    if (det.backdrop_path) showBackdrop(q, tmdbImg(det.backdrop_path, 'original'));
    else if (!series && det.poster_path) { const p = $('detail-poster'); p.onload = () => p.classList.remove('hidden'); p.src = tmdbImg(det.poster_path, 'w780'); }
    const logos = det.images?.logos || [], logo = logos.find(l => l.iso_639_1 === 'pt') || logos.find(l => l.iso_639_1 === 'en');
    const h = q('.detail-info h1'); h.textContent = title;
    if (logo) {
        const i = new Image(); i.alt = title; i.className = 'detail-logo';
        i.onload = () => { h.textContent = ''; h.appendChild(i); };
        i.src = tmdbImg(logo.file_path, 'w500');
    }
    const min = det.runtime, n = det.number_of_seasons;
    q('.hero-meta').textContent = [(det.release_date || det.first_air_date || '').slice(0, 4), ...(det.genres || []).slice(0, 2).map(g => g.name.toLowerCase()),
        series ? (n ? `${n} temporada${n > 1 ? 's' : ''}` : '') : min ? (min < 60 ? `${min} min` : `${Math.floor(min / 60)}h${String(min % 60).padStart(2, '0')}`) : '',
        det.vote_average ? `${Math.round(det.vote_average * 10)}% gostaram` : ''].filter(Boolean).join(', ');
    q('.hero-desc').textContent = det.overview || '';
    const cast = det.credits?.cast || [], names = cast.slice(0, 3).map(p => p.name);
    q('.detail-cast').textContent = names.length ? `Com ${names.length > 1 ? names.slice(0, -1).join(', ') + ' e ' + names.at(-1) : names[0]}` : '';
    const more = q('.detail-more'), people = cast.filter(p => p.profile_path).slice(0, 15);
    if (people.length) more.appendChild(rowOf('Elenco', people, false, null, personCard));
    const alike = (det.recommendations?.results || []).map(r => inMyList(r, series ? 'tv' : 'movie')).filter(Boolean);
    addRow(more, 'Parecidos na sua lista', alike);
}
function paintDetailActions(item, id) {
    const box = document.querySelector('.detail-info .hero-actions'), started = item.type === 'movie' && progressOf(item);
    box.innerHTML = `<button id="detail-play" class="btn-primary pill focusable">${ico('play')}${esc(resumeLabel(item))}</button>${started ? '<button id="detail-restart" class="btn-glass pill focusable">Do início</button>' : ''}<button class="btn-glass pill round focusable" data-fav="${esc(id)}"></button>`;
    $('detail-play').onclick = () => item.type === 'series' ? watchSeries(item) : resumeItem(item);
    if (started) $('detail-restart').onclick = () => playStream(item, [], -1, false);
    const f = box.querySelector('[data-fav]'); paintFav(f); f.onclick = () => toggleFavorite(id);
}

// ---------- Episódios ----------
async function fillEpisodes(item, tmdbReady, current) {
    const all = await loadEpisodes(item);
    if (!current()) return;
    const tabs = $('season-tabs'), list = $('episode-list');
    if (!all.length) {
        list.innerHTML = '<p class="empty-note">O servidor não mandou os episódios.</p><button class="opt-action focusable">Tentar de novo</button>';
        list.lastElementChild.onclick = () => { list.innerHTML = '<div class="loader-ring"></div>'; fillEpisodes(item, tmdbReady, current); };
        return;
    }
    const seasons = [...new Set(all.map(e => e.season))], last = lastEpisodeOf(item);
    let open = null;
    const show = async (season, jump) => {
        open = season;
        [...tabs.children].forEach(b => b.classList.toggle('on', b.dataset.season === season));
        const paint = extra => {
            list.innerHTML = '';
            all.forEach((ep, i) => {
                if (ep.season !== season) return;
                const t = extra.find(x => x.episode_number == ep.episode_num);
                if (t?.name && !/^epis[óo]dio \d+$/i.test(t.name)) ep.name = `${ep.episode_num}. ${t.name}`;
                list.appendChild(episodeRow(ep, all, i, t));
            });
            if (jump) list.querySelector('.now')?.scrollIntoView({ block: 'center' }); else list.scrollTop = 0;
        };
        paint([]);
        const det = await tmdbReady;
        const extra = det?.id ? (await tmdb(`tv/${det.id}/season/${season}`).catch(() => null))?.episodes : null;
        if (extra?.length && current() && open === season) { const at = list.scrollTop; paint(extra); if (!jump) list.scrollTop = at; }
    };
    tabs.innerHTML = '';
    seasons.forEach(s => {
        const b = document.createElement('button');
        b.className = 'season-tab focusable'; b.dataset.season = s; b.textContent = seasons.length > 4 ? `T${s}` : `Temporada ${s}`; b.setAttribute('aria-label', `Temporada ${s}`);
        b.onclick = () => show(s, false); tabs.appendChild(b);
    });
    show(last && seasons.includes(String(last.season)) ? String(last.season) : seasons[0], true);
    tabs.querySelector('.on')?.scrollIntoView({ inline: 'center', block: 'nearest' });
}
function episodeRow(ep, all, index, extra) {
    const b = document.createElement('button'), p = progressOf(ep), seen = isSeen(ep);
    const time = shortDuration(ep.info?.duration) || (extra?.runtime ? `${extra.runtime} min` : '');
    b.className = 'episode-row focusable' + (p ? ' now' : '');
    b.innerHTML = `<span class="ep-num">${esc(ep.episode_num)}</span><span class="ep-text"><b>${esc(ep.name.replace(/^\d+\.\s*/, ''))}</b><small>${esc(p ? remaining(p) : [time, seen ? 'assistido' : ''].filter(Boolean).join(', '))}</small>${p ? `<span class="wide-bar"><i style="width:${p.currentTime / p.duration * 100}%"></i></span>` : ''}${extra?.overview ? `<em class="line-clamp-2">${esc(extra.overview)}</em>` : ''}</span>${ico('play')}`;
    b.onclick = () => playStream(ep, all, index, true);
    return b;
}

// ---------- Elenco ----------
function personCard(p) {
    const b = document.createElement('button');
    b.className = 'person-card focusable';
    b.innerHTML = `<img alt="" loading="lazy" src="${esc(tmdbImg(p.profile_path, 'w185'))}"><b>${esc(p.name)}</b><small>${esc(p.character || '')}</small>`;
    b.onclick = () => showPersonCredits(p.id, p.name);
    return b;
}
async function showPersonCredits(id, name) {
    const modal = $('person-credits-modal'), g = $('person-credits-grid');
    $('person-credits-title').textContent = `${name} na sua lista`;
    g.innerHTML = '<div class="loader-ring"></div>'; modal.classList.remove('hidden');
    let cast = null;
    try { cast = (await tmdb(`person/${id}/combined_credits`))?.cast; } catch (e) {}
    g.innerHTML = '';
    const seen = new Set(), items = (cast || []).filter(c => c.poster_path).sort((a, b) => b.popularity - a.popularity).map(c => inMyList(c, c.media_type)).filter(i => i && !seen.has(getStableItemId(i)) && seen.add(getStableItemId(i)));
    if (!items.length) { g.innerHTML = `<p class="empty-note">${cast ? 'Nenhum outro título na sua lista.' : 'Não consegui buscar agora.'}</p>`; return; }
    items.forEach(i => { const c = createCard(i); c.onclick = () => { closePersonCreditsModal(); expandedCard = null; showDetails(i); }; g.appendChild(c); });
}
function closePersonCreditsModal() { $('person-credits-modal').classList.add('hidden'); }
