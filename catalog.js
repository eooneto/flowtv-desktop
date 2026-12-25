// Filmes, Séries, categorias e busca.
const ROW_SIZE = 20;
let activeNav = 'nav-home', catalogKind = 'movie', catalogCat = null, rowObserver = null, gridObserver = null, searchTimer = null, categoryPick = null;

// ---------- Troca de tela ----------
function showScreen(id) {
    ['home-screen', 'category-screen', 'live-screen'].forEach(s => $(s).classList.toggle('hidden', s !== id));
    if (id !== 'live-screen') closeLive();
    mainApp.classList.toggle('live', id === 'live-screen');
    if (id !== 'home-screen') { stopHero(); $('hero-section').classList.add('hidden'); }
    rowObserver?.disconnect(); gridObserver?.disconnect();
    $('main-scroll').scrollTop = 0; mainApp.classList.remove('scrolled');
}
function goTo(navId) {
    activeNav = navId; lastVisitedPage = { navId };
    document.querySelectorAll('.nav-link').forEach(l => l.classList.toggle('active', l.id === navId));
    if (navId === 'nav-movies') showCatalog('movie');
    else if (navId === 'nav-series') showCatalog('series');
    else if (navId === 'nav-live') showLive();
    else buildHomeScreen();
}
function handleNavClick(e) {
    e.preventDefault();
    clearTimeout(searchTimer); $('search-bar').value = ''; $('menu-pill').classList.remove('searching');
    goTo(e.currentTarget.id);
}

// ---------- Categorias ----------
const kindOf = {
    movie: () => ({ title: 'Filmes', list: allMovies, cats: movieCategories }),
    series: () => ({ title: 'Séries', list: allSeries, cats: seriesCategories }),
    live: () => ({ title: 'Ao vivo', list: allLive, cats: liveCategories })
};
// Só categorias que têm algo, na ordem da lista. O que veio sem categoria fica no fim.
function categoriesOf(kind) {
    const { list, cats } = kindOf[kind](), byId = new Map(cats.map(c => [String(c.category_id), { id: String(c.category_id), name: c.category_name || 'Sem nome', items: [] }]));
    const rest = { id: 'sem', name: 'Outros', items: [] };
    list.forEach(i => { if (allowed(i)) (byId.get(String(i.category_id)) || rest).items.push(i); });
    return [...byId.values(), rest].filter(c => c.items.length);
}
function openCategories(title, options, current, pick) {
    categoryPick = pick;
    $('cat-title').textContent = title;
    const box = $('cat-list'); box.innerHTML = '';
    options.forEach(o => {
        const b = document.createElement('button');
        b.className = 'cat-option focusable' + (o.id === current ? ' on' : '');
        b.innerHTML = `<span>${esc(o.name)}</span><small>${o.count.toLocaleString('pt-BR')}</small>`;
        b.onclick = () => { const go = categoryPick; closeCategories(); go(o.id); };
        box.appendChild(b);
    });
    $('cat-modal').classList.remove('hidden');
    box.querySelector('.on')?.scrollIntoView({ block: 'center' });
}
function closeCategories() { $('cat-modal').classList.add('hidden'); }

// ---------- Filmes e Séries ----------
function catalogBar(title, buttonLabel, onButton, back) {
    $('content-title').textContent = title;
    const b = $('category-btn'), k = $('catalog-back');
    b.classList.toggle('hidden', !buttonLabel); b.onclick = onButton || null;
    b.innerHTML = buttonLabel ? `${esc(buttonLabel)}${ico('down')}` : '';
    k.classList.toggle('hidden', !back); k.onclick = back || null;
}
function clearCatalog() { $('catalog-rows').innerHTML = ''; $('content-grid').innerHTML = ''; }
function pickCategory(cats) {
    const total = cats.reduce((n, c) => n + c.items.length, 0);
    openCategories('Categorias', [{ id: null, name: 'Todas', count: total }, ...cats.map(c => ({ id: c.id, name: c.name, count: c.items.length }))], catalogCat,
        id => id === null ? showCatalog(catalogKind) : showCategory(catalogKind, id));
}
function showCatalog(kind) {
    catalogKind = kind; catalogCat = null;
    showScreen('category-screen'); clearCatalog();
    const { title } = kindOf[kind](), cats = categoriesOf(kind);
    startHeroCarousel(kind);
    catalogBar(title, cats.length > 1 ? 'Categorias' : '', () => pickCategory(cats));
    if (!cats.length) { showGrid([], currentProfile?.isKids ? 'Sua lista não tem uma categoria infantil aqui.' : 'Sua lista não tem nada aqui.'); return; }
    if (cats.length === 1) { showGrid(cats[0].items); return; }
    const popular = (kind === 'movie' ? availablePopularMovies : availablePopularSeries).filter(allowed), rows = $('catalog-rows');
    addRow(rows, 'Em alta', popular);
    chunked(rows, cats, c => rowOf(c.name, c.items.slice(0, ROW_SIZE), false, c.items.length > ROW_SIZE ? () => showCategory(kind, c.id) : null), 5, o => { rowObserver = o; });
}
function showCategory(kind, id) {
    const cats = categoriesOf(kind), cat = cats.find(c => c.id === id);
    if (!cat) { showCatalog(kind); return; }
    catalogKind = kind; catalogCat = id;
    showScreen('category-screen'); clearCatalog(); pageWithoutHero('category-screen');
    catalogBar(cat.name, 'Categorias', () => pickCategory(cats), () => showCatalog(kind));
    showGrid(cat.items);
}
function pageWithoutHero(id) { $(id).classList.remove('over-hero'); $(id).classList.add('no-hero'); }

// Desenha aos poucos: listas de IPTV passam de 20 mil itens.
function chunked(parent, items, make, size, keep, root = $('main-scroll')) {
    let done = 0;
    const end = document.createElement('div'); end.className = 'chunk-end'; parent.appendChild(end);
    const more = () => {
        const f = document.createDocumentFragment();
        items.slice(done, done + size).forEach(i => f.appendChild(make(i)));
        done += size; parent.insertBefore(f, end);
        if (done >= items.length) { o.disconnect(); end.remove(); }
    };
    const o = new IntersectionObserver(es => {
        if (!es.some(e => e.isIntersecting)) return;
        more();
        if (end.isConnected) { o.unobserve(end); o.observe(end); }
    }, { root, rootMargin: '900px' });
    keep(o); more();
    if (end.isConnected) o.observe(end);
}
function showGrid(items, empty = 'Nada por aqui.') {
    const g = $('content-grid'); g.innerHTML = '';
    if (!items.length) { g.innerHTML = `<p class="empty-note">${esc(empty)}</p>`; return; }
    g.classList.toggle('channels', items[0].type === 'group');
    chunked(g, items, createCard, 60, o => { gridObserver = o; });
}

// ---------- Busca ----------
const plain = s => String(s).normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase();
const plainNames = new WeakMap();
function plainName(i) { let n = plainNames.get(i); if (n === undefined) plainNames.set(i, n = plain(i.name)); return n; }
function handleSearch() { clearTimeout(searchTimer); searchTimer = setTimeout(runSearch, 180); }
function runSearch() {
    const text = $('search-bar').value.trim(), words = plain(text).split(/\s+/).filter(Boolean);
    if (text.length < 2) { if (lastVisitedPage.navId === null) goTo(activeNav); return; }
    lastVisitedPage = { navId: null };
    const find = list => {
        const hits = list.filter(i => { const n = plainName(i); return words.every(w => n.includes(w)) && allowed(i); });
        const first = words.join(' ');
        return hits.map(i => [plainName(i).startsWith(first) ? 0 : 1, i]).sort((a, b) => a[0] - b[0]).map(x => x[1]);
    };
    const found = [['Filmes', find(allMovies)], ['Séries', find(allSeries)], ['Canais', find(allLive)]].filter(f => f[1].length);
    renderSearch(text, found);
}
function renderSearch(text, found) {
    showScreen('category-screen'); clearCatalog(); pageWithoutHero('category-screen');
    document.querySelectorAll('.nav-link').forEach(l => l.classList.remove('active'));
    catalogBar(found.length ? `Resultados para “${text}”` : `Nada encontrado para “${text}”`);
    if (!found.length) { showGrid([], 'Tente só uma parte do nome, ou o título original.'); return; }
    if (found.length === 1) { showGrid(found[0][1]); return; }
    found.forEach(([title, items]) => addRow($('catalog-rows'), title, items.slice(0, ROW_SIZE), false, items.length > ROW_SIZE ? () => {
        clearCatalog(); $('main-scroll').scrollTop = 0;
        catalogBar(`${title} com “${text}”`, '', null, () => renderSearch(text, found)); showGrid(items);
    } : null));
}
