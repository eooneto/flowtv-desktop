// Entrada na conta e perfis.
const scene = (a, b, body) => 'data:image/svg+xml;utf8,' + encodeURIComponent(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><defs><linearGradient id="g" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${a}"/><stop offset="1" stop-color="${b}"/></linearGradient></defs><rect width="100" height="100" fill="url(#g)"/>${body}</svg>`);
const DEFAULT_AVATARS = [
    scene('#221a4e', '#c2566a', '<circle cx="52" cy="42" r="19" fill="#ffb27a"/><path d="M0 100V44h11v18h9V54h13v14h9V32h7v-7h2v7h8v36h9V50h14v14h9V36h9v64z" fill="#35205c"/><path d="M0 100V78h16V68h14v14h29V70h17v11h24v19z" fill="#160e30"/>'),
    scene('#12332f', '#6f9a77', '<circle cx="50" cy="33" r="12" fill="#dcecc2"/><path d="M0 72l14-32 21 30 17-22 22 26 14-32 12 20v38H0z" fill="#2e6f5b"/><path d="M0 100V58l21 26 18-15h22l18 15 21-24v40z" fill="#123f3a"/>'),
    scene('#090d24', '#38296f', '<g transform="rotate(-8 50 46)"><path d="M8 46c0-7 84-7 84 0" fill="none" stroke="#c78a72" stroke-width="3"/><circle cx="50" cy="44" r="24" fill="#d9668b"/><path d="M59 22a24 24 0 0 1-12 46 24 24 0 0 0 12-46z" fill="#7d2f73"/><path d="M8 46c0 8 84 8 84 0" fill="none" stroke="#f3c79a" stroke-width="3"/></g><path d="M0 88q50-8 100 0v12H0z" fill="#04061a"/>'),
    scene('#f0a65a', '#d9574c', '<circle cx="50" cy="40" r="17" fill="#ffe3a8"/><path d="M0 66q28-16 52 0t48-4v38H0z" fill="#9b3042"/><path d="M0 82q30-14 58 0t42-2v20H0z" fill="#571c36"/>'),
    scene('#0d2546', '#3f86a8', '<circle cx="70" cy="28" r="10" fill="#f4f1dc"/><path d="M0 62q12-9 25 0t25 0 25 0 25 0v38H0z" fill="#1d5f86"/><path d="M0 76q12-9 25 0t25 0 25 0 25 0v24H0z" fill="#123f63"/><path d="M36 58h30l-6 9H42zM50 28v28H37z" fill="#f4f1dc"/>'),
    scene('#1b1c3d', '#46508f', '<path d="M66 20a17 17 0 1 0 9 27 15 15 0 0 1-9-27z" fill="#f2e6b8"/><g fill="#10122b"><path d="M16 88l12-40 12 40zM38 92l14-52 14 52zM64 90l11-36 11 36z"/><path d="M0 86h100v14H0z"/></g>'),
    scene('#3a1730', '#b3476b', '<path d="M50 78S20 60 20 40a16 16 0 0 1 30-8 16 16 0 0 1 30 8c0 20-30 38-30 38z" fill="#ff9aa6"/>'),
    scene('#123b36', '#2f8d72', '<circle cx="50" cy="55" r="27" fill="#f5c451"/><path d="M27 41l3-19 17 9zM73 41l-3-19-17 9z" fill="#f5c451"/><circle cx="41" cy="52" r="4" fill="#20342e"/><circle cx="59" cy="52" r="4" fill="#20342e"/><path d="M46 61h8l-4 5z" fill="#20342e"/>')
];

// ---------- Fundo ----------
function setAmbient(path) { if (!path) return; const i = $('ambient').querySelector('img'); i.onload = () => i.classList.add('on'); i.src = tmdbImg(path, 'w1280'); }
function showOuter(id) {
    if (id !== 'login-screen') endGuide();
    [loginScreen, profileScreen, mainApp].forEach(s => s.classList.toggle('hidden', s.id !== id));
    $('ambient').classList.toggle('hidden', id !== 'profile-screen');
}

// ---------- Entrar ----------
// Quem só tem o link da lista cola no campo do servidor: usuário e senha já vêm nele.
function readListLink() {
    let u;
    const m3u = !$('form-m3u').classList.contains('hidden');
    try { u = new URL($(m3u ? 'm3u-url' : 'xtream-url').value.trim()); } catch (e) { return; }
    const user = u.searchParams.get('username'), pass = u.searchParams.get('password');
    if (!user || !pass || !/get\.php$/.test(u.pathname)) return;
    if (m3u) setListTab(false);
    $('xtream-user').value = user; $('xtream-pass').value = pass; $('xtream-url').value = u.origin;
    $('error-message').textContent = '';
}
function showLogin(message = '') {
    if (loginScreen.classList.contains('hidden')) openSetup(['lista'], message); else $('error-message').textContent = message;
    if (message) sound.play('erro');
}
// Na primeira abertura, e uma vez para quem vem de uma versão sem as chaves, mostra o passo a passo.
function startApp() {
    if (localStorage.getItem('setupDone')) { checkSavedLogin(); return; }
    openSetup(localStorage.getItem('flowTvLogin') ? SETUP_STEPS.slice(0, 3) : SETUP_STEPS);
}
async function checkSavedLogin() {
    let saved = null;
    try { saved = JSON.parse(localStorage.getItem('flowTvLogin')); } catch (e) {}
    if (!saved?.details) { showLogin(); return; }
    if (saved.type === 'm3u') { setListTab(true); $('m3u-url').value = saved.details.url; }
    else {
    $('xtream-user').value = saved.details.user; $('xtream-pass').value = saved.details.pass; $('xtream-url').value = saved.details.serverUrl;
    }
    loadingOverlay.classList.add('show');
    await processXtreamLogin();
    loadingOverlay.classList.remove('show');
}
async function processXtreamLogin() {
    readListLink();
    if (!$('form-m3u').classList.contains('hidden')) { await processM3uLogin(); return; }
    const btn = $('login-xtream-btn'), user = $('xtream-user').value.trim(), pass = $('xtream-pass').value.trim();
    let serverUrl = $('xtream-url').value.trim().replace(/\/+$/, '');
    if (!user || !pass || !serverUrl) { showLogin('Preencha o servidor, o usuário e a senha.'); return; }
    if (!/^https?:\/\//i.test(serverUrl)) serverUrl = 'http://' + serverUrl;
    xtreamCredentials = { user, pass, serverUrl };
    $('error-message').textContent = ''; btn.disabled = true; btn.textContent = 'Entrando…';
    try {
        const r = await fetch(`${serverUrl}/player_api.php?username=${user}&password=${pass}`);
        if (!r.ok) throw new Error('O servidor recusou a conexão.');
        const auth = await r.json().catch(() => { throw new Error('Este endereço não respondeu como uma lista de IPTV.'); });
        if (Number(auth.user_info?.auth) !== 1) { localStorage.removeItem('flowTvLogin'); throw new Error('Usuário ou senha não conferem.'); }
        currentAccountKey = `xtream_${serverUrl}_${user}`;
        localStorage.setItem('flowTvLogin', JSON.stringify({ type: 'xtream', details: xtreamCredentials }));
        btn.textContent = 'Carregando a sua lista…';
        await fetchContent();
        localStorage.setItem('setupDone', '1');
        showProfileScreen();
    } catch (err) {
        showLogin(err instanceof TypeError ? 'Não consegui falar com o servidor. Confira o endereço e a internet, e tente de novo.' : err.message);
    } finally { btn.disabled = false; btn.textContent = 'Entrar'; }
}
async function processM3uLogin() {
    const btn = $('login-xtream-btn'); let url = $('m3u-url').value.trim();
    if (!url) { showLogin('Cole o link da lista.'); return; }
    if (!/^https?:\/\//i.test(url)) url = 'http://' + url;
    xtreamCredentials = { m3u: url }; currentAccountKey = `m3u_${url}`;
    $('error-message').textContent = ''; btn.disabled = true; btn.textContent = 'Carregando a sua lista…';
    try {
        await fetchContent();
        localStorage.setItem('flowTvLogin', JSON.stringify({ type: 'm3u', details: { url } }));
        localStorage.setItem('setupDone', '1');
        showProfileScreen();
    } catch (err) { showLogin(err.message); }
    finally { btn.disabled = false; btn.textContent = 'Entrar'; }
}
function logout() { localStorage.removeItem('flowTvLogin'); window.location.reload(); }

// ---------- Perfis ----------
let editingProfiles = false;
// Os ícones antigos são SVG com aspas dentro do endereço.
const cssUrl = u => `url("${u.replace(/"/g, "%22")}")`;
const paintAvatar = (el, p) => { el.style.backgroundImage = p.avatar ? cssUrl(p.avatar) : ''; el.textContent = p.avatar ? '' : (p.name || '?').charAt(0).toUpperCase(); };
function showProfileScreen() {
    showOuter('profile-screen');
    profiles = JSON.parse(localStorage.getItem(`profiles_${currentAccountKey}`) || '[]');
    if (!profiles.length) editingProfiles = false;
    setAmbient([...featuredContent, ...availablePopularMovies, ...availablePopularSeries].find(i => i.backdrop_path)?.backdrop_path);
    $('profile-title').textContent = !profiles.length ? 'Crie o primeiro perfil' : editingProfiles ? 'Qual perfil você quer mudar?' : 'Quem está assistindo?';
    const c = $('profiles-container'); c.innerHTML = '';
    profiles.forEach(p => {
        const b = document.createElement('button');
        b.className = 'profile-card focusable';
        b.innerHTML = `<span class="profile-avatar"></span><b>${esc(p.name)}</b>${p.isKids ? '<small>Perfil infantil</small>' : ''}`;
        paintAvatar(b.firstElementChild, p);
        b.onclick = () => editingProfiles ? showProfileModal(p) : selectProfile(p.id);
        c.appendChild(b);
    });
    if (profiles.length < MAX_PROFILES && !editingProfiles) {
        const a = document.createElement('button');
        a.className = 'profile-card add focusable'; a.innerHTML = `<span class="profile-avatar">${ico('plus')}</span><b>Adicionar</b>`;
        a.onclick = () => showProfileModal(); c.appendChild(a);
    }
    $('edit-profiles').classList.toggle('hidden', !profiles.length);
    $('edit-profiles').textContent = editingProfiles ? 'Pronto' : 'Editar perfis';
}
function selectProfile(id) {
    currentProfile = profiles.find(p => p.id === id);
    if (!currentProfile) return;
    showOuter('main-app');
    $('current-profile-name').textContent = currentProfile.name;
    paintAvatar($('profile-btn'), currentProfile);
    loadProfileData(); liveCat = 'todos'; goTo('nav-home');
}
function switchProfile() {
    showScreen(null); currentProfile = null; continueWatching = []; watchedHistory = []; favorites = [];
    showProfileScreen();
}
function showProfileModal(p = null) {
    editingProfile = p; selectedAvatarUrl = p?.avatar || DEFAULT_AVATARS[profiles.length % DEFAULT_AVATARS.length];
    $('profile-modal-title').textContent = p ? 'Editar perfil' : 'Novo perfil';
    $('profile-name-input').value = p?.name || ''; $('profile-kids-checkbox').checked = !!p?.isKids;
    $('profile-error').textContent = ''; paintAvatar($('profile-preview'), { avatar: selectedAvatarUrl });
    profileModal.classList.remove('hidden'); $('profile-name-input').focus();
}
function closeProfileModal() { profileModal.classList.add('hidden'); editingProfile = null; selectedAvatarUrl = null; }
function saveProfile() {
    const name = $('profile-name-input').value.trim(), isKids = $('profile-kids-checkbox').checked;
    if (!name) { $('profile-error').textContent = 'Escreva um nome para o perfil.'; $('profile-name-input').focus(); return; }
    if (editingProfile) Object.assign(editingProfile, { name, isKids, avatar: selectedAvatarUrl });
    else profiles.push({ id: Date.now(), name, isKids, avatar: selectedAvatarUrl });
    localStorage.setItem(`profiles_${currentAccountKey}`, JSON.stringify(profiles));
    closeProfileModal(); editingProfiles = false; showProfileScreen();
}
async function showAvatarModal() {
    const g = $('avatar-grid'); let chosen = selectedAvatarUrl;
    g.innerHTML = ''; avatarModal.classList.remove('hidden');
    const add = (title, urls) => {
        if (!urls.length) return;
        const h = document.createElement('h4'), box = document.createElement('div');
        h.textContent = title; box.className = 'avatar-options';
        urls.forEach((u, i) => {
            const b = document.createElement('button');
            b.className = 'avatar-option focusable' + (u === chosen ? ' on' : ''); b.style.backgroundImage = cssUrl(u); b.setAttribute('aria-label', `${title} ${i + 1}`);
            b.onclick = () => { selectedAvatarUrl = u; paintAvatar($('profile-preview'), { avatar: u }); closeAvatarModal(); };
            box.appendChild(b);
        });
        g.append(h, box);
    };
    const posters = list => list.filter(i => i.poster_path).slice(0, 8).map(i => tmdbImg(i.poster_path, 'w185'));
    add('Clássicos', DEFAULT_AVATARS); add('Séries', posters(availablePopularSeries));
    try { add('Animações', posters((await tmdb('discover/movie', { with_genres: 16, sort_by: 'popularity.desc' }))?.results || [])); } catch (e) {}
}
function closeAvatarModal() { avatarModal.classList.add('hidden'); $('profile-name-input').focus(); }
function setupPeople() {
    $('login-form').onsubmit = e => { e.preventDefault(); processXtreamLogin(); };
    $('xtream-url').addEventListener('input', readListLink);
    $('edit-profiles').onclick = () => { editingProfiles = !editingProfiles; showProfileScreen(); };
    $('profile-form').onsubmit = e => { e.preventDefault(); saveProfile(); };
    $('cancel-profile-btn').onclick = closeProfileModal;
    $('change-avatar-btn').onclick = showAvatarModal;
    $('cancel-avatar-btn').onclick = closeAvatarModal;
    $('switch-profile-btn').onclick = switchProfile;
    $('logout-btn').onclick = logout;
}
