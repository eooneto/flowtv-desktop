// Primeira abertura: boas-vindas, chave do TMDB, chave das legendas e a lista.
const APP_NAME = 'FlowTV';
const SETUP_STEPS = ['ola', 'capas', 'legendas', 'lista'];
let setupSteps = SETUP_STEPS, setupAt = 0;

// ---------- TMDB ----------
// A chave é de cada pessoa e fica só no aparelho dela.
let TMDB_API_KEY = localStorage.getItem('tmdbKey') || '';
function readTmdbKey(text) {
    const t = text.trim();
    if (/^[0-9a-f]{32}$/i.test(t)) return t.toLowerCase();
    // Quem copia o "Token de leitura" também acerta: a chave vem dentro dele.
    try { const aud = JSON.parse(atob(t.split('.')[1].replace(/-/g, '+').replace(/_/g, '/'))).aud; return /^[0-9a-f]{32}$/i.test(aud) ? aud : ''; } catch (e) { return ''; }
}
// Devolve uma mensagem de erro, ou vazio quando deu certo.
async function saveTmdbKey(text) {
    const key = readTmdbKey(text);
    if (!key) return 'Esta chave parece incompleta. Ela tem 32 letras e números.';
    try {
        const r = await fetch(`https://api.themoviedb.org/3/authentication?api_key=${key}`);
        if (r.status === 401) return 'O TMDB não aceitou esta chave.';
        if (!r.ok) return 'O TMDB não respondeu direito. Tente de novo.';
    } catch (e) { return 'Não consegui falar com o TMDB. Confira a internet.'; }
    TMDB_API_KEY = key; localStorage.setItem('tmdbKey', key);
    return '';
}

// ---------- Passos ----------
function openSetup(steps, message = '') {
    setupSteps = steps; setupAt = 0;
    showOuter('login-screen');
    $('setup-dots').innerHTML = steps.length > 1 ? steps.map(() => '<i></i>').join('') : '';
    $('error-message').textContent = message;
    paintStep(0); flow.start();
}
function paintStep(dir) {
    const id = setupSteps[setupAt];
    document.querySelectorAll('.setup-step').forEach(s => {
        const on = s.dataset.step === id;
        s.classList.toggle('hidden', !on);
        if (on && dir && !calmMotion.matches) s.animate([{ opacity: 0, transform: `translateX(${dir * 70}px) scale(.98)`, filter: 'blur(8px)' }, { opacity: 1, transform: 'none', filter: 'none' }], { duration: 620, easing: 'cubic-bezier(.2,.9,.25,1)' });
    });
    [...$('setup-dots').children].forEach((d, i) => d.classList.toggle('on', i === setupAt));
    $('setup-back').classList.toggle('hidden', setupAt === 0);
    $('setup-skip').classList.toggle('hidden', !['capas', 'legendas'].includes(id));
    $('setup-next').classList.toggle('hidden', id === 'lista');
    $('setup-next').textContent = id === 'ola' ? 'Começar' : 'Próximo';
    $('setup-foot').classList.toggle('alone', setupSteps.length === 1);
    if (dir) flow.push();
    if (!dir || !document.querySelector('.setup-step:not(.hidden) input:not([type=checkbox])')) return;
    document.querySelector('.setup-step:not(.hidden) .form-input:not(.hidden *)')?.focus({ preventScroll: true });
}
function moveStep(dir) {
    if (setupAt + dir >= setupSteps.length) { finishSetup(); return; }
    if (setupAt + dir < 0) return;
    setupAt += dir; paintStep(dir);
}
// Quem já tinha a conta salva só passa pelas chaves e volta para ela.
function finishSetup() { localStorage.setItem('setupDone', '1'); checkSavedLogin(); }
async function nextStep() {
    const id = setupSteps[setupAt], next = $('setup-next'), say = t => { const m = $(`${id}-message`); if (m) m.textContent = t; };
    if (id === 'capas' || id === 'legendas') {
        const field = $(id === 'capas' ? 'setup-tmdb' : 'setup-subs'), text = field.value.trim();
        const has = id === 'capas' ? !!TMDB_API_KEY : (await electronAPI.subs.status()).data?.hasKey;
        if (!text && !has) { say('Cole a chave aqui, ou toque em Pular.'); field.focus(); return; }
        if (text) {
            next.disabled = true; say('Conferindo…');
            let error = '';
            if (id === 'capas') error = await saveTmdbKey(text);
            else { const r = await electronAPI.subs.save({ key: text }); if (!r.ok) error = subsError(r); }
            next.disabled = false; say(error);
            if (error) { field.focus(); return; }
            field.value = '';
        }
    }
    moveStep(1);
}
function setListTab(m3u) {
    $('tab-xtream').classList.toggle('on', !m3u); $('tab-m3u').classList.toggle('on', m3u);
    $('tab-xtream').setAttribute('aria-pressed', !m3u); $('tab-m3u').setAttribute('aria-pressed', m3u);
    $('form-xtream').classList.toggle('hidden', m3u); $('form-m3u').classList.toggle('hidden', !m3u);
    $('error-message').textContent = '';
}

// ---------- Fundo em movimento ----------
const flow = (() => {
    let gl, uniforms, frame = 0, last = 0, time = 40, speed = 1;
    const SHADER = `precision highp float; uniform vec2 r; uniform float t;
        float h(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
        float n(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(h(i),h(i+vec2(1,0)),f.x),mix(h(i+vec2(0,1)),h(i+vec2(1,1)),f.x),f.y);}
        void main(){vec2 u=gl_FragCoord.xy/r;float s=t*.09,l=0.,x=u.x*r.x/r.y;
        for(int i=0;i<6;i++){float k=float(i);
        float c=.06+.155*k+.34*(n(vec2(x*.75+k*2.3-s,s*.6+k*1.7))-.5)+.05*sin(x*1.9+k*1.4+s*1.6);
        float d=u.y-c;float e=d>0.?exp(-d*(5.5+k)):exp(d*110.);
        l+=e*(.05+.5*pow(n(vec2(x*1.3-s*1.4+k*3.1,s*.8+k)),2.));}
        l*=mix(.35,1.15,smoothstep(.05,.8,u.x))*mix(1.,.55,smoothstep(.55,1.,u.y));
        l+=(h(gl_FragCoord.xy+fract(t))-.5)*.012;
        gl_FragColor=vec4(vec3(.031,.031,.04)+l*vec3(.60,.63,.72),1.);}`;
    function init() {
        const c = $('flow-bg');
        gl = c.getContext('webgl', { antialias: false, powerPreference: 'low-power' });
        if (!gl) return false;
        const p = gl.createProgram();
        [[gl.VERTEX_SHADER, 'attribute vec2 a;void main(){gl_Position=vec4(a,0,1);}'], [gl.FRAGMENT_SHADER, SHADER]].forEach(([type, src]) => { const s = gl.createShader(type); gl.shaderSource(s, src); gl.compileShader(s); gl.attachShader(p, s); });
        gl.linkProgram(p);
        if (!gl.getProgramParameter(p, gl.LINK_STATUS)) { gl = null; return false; }
        gl.useProgram(p); gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer());
        gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);
        gl.enableVertexAttribArray(0); gl.bindAttribLocation(p, 0, 'a');
        gl.vertexAttribPointer(gl.getAttribLocation(p, 'a'), 2, gl.FLOAT, false, 0, 0);
        uniforms = { r: gl.getUniformLocation(p, 'r'), t: gl.getUniformLocation(p, 't') };
        return true;
    }
    function draw() {
        const c = gl.canvas, w = Math.round(innerWidth * .5), hgt = Math.round(innerHeight * .5);
        if (c.width !== w || c.height !== hgt) { c.width = w; c.height = hgt; }
        gl.viewport(0, 0, w, hgt); gl.uniform2f(uniforms.r, w, hgt); gl.uniform1f(uniforms.t, time);
        gl.drawArrays(gl.TRIANGLES, 0, 3);
    }
    // 30 quadros por segundo em meia resolução bastam para um fundo e poupam o computador.
    function loop(now) {
        if (loginScreen.classList.contains('hidden')) { frame = 0; return; }
        frame = requestAnimationFrame(loop);
        if (now - last < 32) return;
        const dt = Math.min(.1, (now - last) / 1000); last = now;
        speed += (1 - speed) * .04; time += dt * speed; draw();
    }
    return {
        start() { if (!gl && !init()) return; draw(); if (!calmMotion.matches && !frame) frame = requestAnimationFrame(loop); },
        push() { speed = 9; }
    };
})();

function setupFirstRun() {
    document.querySelectorAll('.app-name').forEach(e => { e.textContent = APP_NAME; });
    $('setup-back').innerHTML = ico('back');
    $('setup-back').onclick = () => moveStep(-1);
    $('setup-next').onclick = nextStep;
    $('setup-skip').onclick = () => { ['setup-tmdb', 'setup-subs'].forEach(i => { $(i).value = ''; }); ['capas-message', 'legendas-message'].forEach(i => { $(i).textContent = ''; }); moveStep(1); };
    document.querySelectorAll('.key-form').forEach(f => { f.onsubmit = e => { e.preventDefault(); nextStep(); }; });
    $('tab-xtream').onclick = () => setListTab(false); $('tab-m3u').onclick = () => setListTab(true);
    $('tmdb-save').onclick = async () => {
        const msg = $('tmdb-message'), text = $('tmdb-key').value.trim();
        if (!text) { msg.textContent = 'Cole a chave primeiro.'; return; }
        msg.textContent = 'Conferindo…'; $('tmdb-save').disabled = true;
        const error = await saveTmdbKey(text);
        $('tmdb-save').disabled = false; msg.textContent = error || 'Pronto. As capas já estão chegando.';
        if (error) return;
        $('tmdb-key').value = ''; $('tmdb-key').placeholder = 'Chave salva';
        await loadPopular();
        if (currentProfile && !playerOpen() && lastVisitedPage.navId === 'nav-home') buildHomeScreen();
    };
}
