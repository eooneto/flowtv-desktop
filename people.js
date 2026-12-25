// Entrada na conta e perfis.
const DEFAULT_AVATARS = Array.from({ length: 12 }, (_, i) => `avatares/${i}.svg`);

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
const paintAvatar = (el, p) => { el.style.backgroundImage = p.avatar ? cssUrl(p.avatar) : ''; el.style.backgroundPosition = 'center 20%'; el.textContent = p.avatar ? '' : (p.name || '?').charAt(0).toUpperCase(); };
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
// Rostos do elenco, com o nome do personagem. Só animação fica de fora: lá a foto é de quem dubla.
const FACE_TITLES = ['tv/100088', 'movie/414906', 'tv/66732', 'movie/475557', 'tv/1396', 'movie/157336', 'tv/1399', 'movie/438631', 'tv/76479', 'movie/293660', 'tv/119051', 'movie/299534', 'tv/82856', 'movie/634649', 'tv/71446', 'movie/603', 'tv/60574', 'movie/245891', 'tv/1402', 'movie/671', 'movie/11'];
const faceCache = new Map();
function facesOf(ref) {
    if (!faceCache.has(ref)) faceCache.set(ref, (async () => {
        const credits = ref.startsWith('tv') ? 'aggregate_credits' : 'credits', d = await tmdb(ref, { append_to_response: credits });
        if (!d || d.genres?.some(g => g.id === 16)) return null;
        const people = (d[credits]?.cast || []).filter(c => c.profile_path).slice(0, 8).map(c => ({ name: (c.roles?.[0]?.character || c.character || c.name).split(/ \/ | \(/)[0], url: tmdbImg(c.profile_path, 'h632'), small: tmdbImg(c.profile_path, 'w185') }));
        return people.length ? { title: d.title || d.name, people } : null;
    })().catch(() => { faceCache.delete(ref); return null; }));
    return faceCache.get(ref);
}
let avatarRun = 0;
async function showAvatarModal() {
    $('avatar-search').value = ''; avatarModal.classList.remove('hidden');
    $('avatar-search').classList.toggle('hidden', !localStorage.getItem('tmdbKey'));
    await fillAvatars('');
}
async function fillAvatars(query) {
    const g = $('avatar-grid'), run = ++avatarRun; g.innerHTML = ''; g.scrollTop = 0;
    const add = (title, list) => {
        const h = document.createElement('h4'), box = document.createElement('div');
        h.textContent = title; box.className = 'avatar-options';
        list.forEach(a => {
            const b = document.createElement('button'), face = document.createElement('span');
            b.className = 'avatar-option focusable' + (a.url === selectedAvatarUrl ? ' on' : ''); b.setAttribute('aria-label', a.name);
            face.style.backgroundImage = cssUrl(a.small || a.url); b.append(face);
            if (a.small) { const n = document.createElement('small'); n.textContent = a.name; b.append(n); }
            b.onclick = () => { selectedAvatarUrl = a.url; paintAvatar($('profile-preview'), { avatar: a.url }); closeAvatarModal(); };
            box.append(b);
        });
        g.append(h, box);
    };
    const say = text => { const m = document.createElement('p'); m.textContent = text; g.append(m); return m; };
    if (!query) add('Do Nite', DEFAULT_AVATARS.map((url, i) => ({ url, name: `Desenho ${i + 1}` })));
    if (!localStorage.getItem('tmdbKey')) { say('Com uma chave do TMDB, aparecem aqui também personagens de filmes e séries.'); return; }
    const wait = say('Buscando personagens…');
    let refs = FACE_TITLES;
    if (query) {
        const found = await tmdb('search/multi', { query }).catch(() => null);
        refs = (found?.results || []).filter(r => r.media_type === 'movie' || r.media_type === 'tv').slice(0, 5).map(r => `${r.media_type}/${r.id}`);
    }
    let any = false; const all = refs.map(facesOf);
    for (const one of all) { const f = await one; if (run !== avatarRun) return; if (f) { any = true; wait.remove(); add(f.title, f.people); } }
    if (run === avatarRun && !any) wait.textContent = query ? 'Não achei personagens com esse nome.' : 'Não consegui buscar os personagens agora.';
}
function closeAvatarModal() { avatarRun++; avatarModal.classList.add('hidden'); $('profile-name-input').focus(); }
function setupPeople() {
    $('login-form').onsubmit = e => { e.preventDefault(); processXtreamLogin(); };
    $('xtream-url').addEventListener('input', readListLink);
    $('edit-profiles').onclick = () => { editingProfiles = !editingProfiles; showProfileScreen(); };
    $('profile-form').onsubmit = e => { e.preventDefault(); saveProfile(); };
    $('cancel-profile-btn').onclick = closeProfileModal;
    $('change-avatar-btn').onclick = showAvatarModal;
    $('cancel-avatar-btn').onclick = closeAvatarModal;
    let typing; $('avatar-search').oninput = e => { clearTimeout(typing); typing = setTimeout(() => fillAvatars(e.target.value.trim()), 400); };
    $('switch-profile-btn').onclick = switchProfile;
    $('logout-btn').onclick = logout;
}
