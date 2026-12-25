// Primeira abertura: boas-vindas, chave do TMDB, chave das legendas e a lista.
const APP_NAME = 'Nite';
const LOGO = '<svg viewBox="90 50 1860 422" fill="currentColor" aria-hidden="true"><path d="M185 470C290 375 390 326 490 326 650 326 740 447 840 446 862 446 878 440 892 430 860 472 800 505 742 505 610 505 530 390 395 390 320 390 250 420 185 470ZM98 572C180 505 250 468 330 468 500 468 590 598 700 598 755 598 810 575 849 535 810 610 720 660 622 660 470 660 390 523 245 523 190 523 140 545 98 572Z" transform="translate(0 -222)"/><path fill-rule="evenodd" d="M937 94H1003L1179 316V94H1258V459H1195L1014 235V459H937ZM1312 177H1393V459H1312ZM1353 57A45 45 0 0 1 1353 147 45 45 0 0 1 1353 57ZM1470 94H1548V177H1623V241H1548V355C1548 394 1572 403 1624 391L1628 452C1605 461 1585 465 1560 465 1505 465 1470 430 1470 370V241H1427V177H1470ZM1940 341H1727C1733 380 1760 405 1797 405 1828 405 1850 392 1862 369L1920 402C1895 442 1850 465 1795 465 1708 465 1647 402 1647 315 1647 228 1710 165 1795 165 1882 165 1942 228 1942 313 1942 323 1941 332 1940 341ZM1727 291H1862C1855 253 1830 231 1795 231 1760 231 1734 253 1727 291Z"/></svg>';
const SETUP_STEPS = ['ola', 'capas', 'legendas', 'lista'];
let setupSteps = SETUP_STEPS, setupAt = 0, guided = false;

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
    guided = steps.length > 1;
    if (guided) { sound.play('abrir'); sound.startMusic(1.6); }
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
    setupAt += dir; paintStep(dir); sound.play(dir > 0 ? 'avancar' : 'voltar');
}
// O som de conclusão toca quando a pessoa sai do guia para os perfis.
function endGuide() {
    if (!guided) return;
    guided = false; sound.stopMusic(); sound.play('concluir');
}
// Quem já tinha a conta salva só passa pelas chaves e volta para ela.
function finishSetup() { localStorage.setItem('setupDone', '1'); checkSavedLogin(); }
async function nextStep() {
    const id = setupSteps[setupAt], next = $('setup-next'), say = t => { const m = $(`${id}-message`); if (m) m.textContent = t; };
    if (id === 'capas' || id === 'legendas') {
        const field = $(id === 'capas' ? 'setup-tmdb' : 'setup-subs'), text = field.value.trim();
        const has = id === 'capas' ? !!TMDB_API_KEY : (await electronAPI.subs.status()).data?.hasKey;
        if (!text && !has) { sound.play('erro'); say('Cole a chave aqui, ou toque em Pular.'); field.focus(); return; }
        if (text) {
            next.disabled = true; say('Conferindo…');
            let error = '';
            if (id === 'capas') error = await saveTmdbKey(text);
            else { const r = await electronAPI.subs.save({ key: text }); if (!r.ok) error = subsError(r); }
            next.disabled = false; say(error);
            if (error) { sound.play('erro'); field.focus(); return; }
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
    let gl, flat, uniforms, frame = 0, last = 0, time = 40, speed = 1;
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
        if (!gl) { flat = c.getContext('2d'); return !!flat; }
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
    // Sem placa de vídeo não há WebGL: as mesmas ondas em desenho 2D, mais simples.
    function drawFlat() {
        const c = flat.canvas, w = c.width = Math.round(innerWidth * .4), hgt = c.height = Math.round(innerHeight * .4), s = time * .09;
        flat.fillStyle = '#08080a'; flat.fillRect(0, 0, w, hgt);
        for (let k = 5; k >= 0; k--) {
            const top = x => hgt * (1 - (.1 + .155 * k + .1 * Math.sin(x * 1.5 + k * 2.3 - s * 1.7) + .05 * Math.sin(x * 2.9 + k * 1.4 + s * 1.6)));
            flat.beginPath(); flat.moveTo(0, top(0));
            for (let x = 0; x < w + 6; x += 6) flat.lineTo(x, top(x / hgt));
            flat.lineTo(w, hgt * 1.1); flat.lineTo(0, hgt * 1.1);
            flat.fillStyle = '#08080a'; flat.fill();
            // A luz fica logo acima da crista, mais forte à direita.
            flat.save(); flat.globalCompositeOperation = 'lighter'; flat.beginPath(); flat.moveTo(0, top(0));
            for (let x = 0; x < w + 6; x += 6) flat.lineTo(x, top(x / hgt));
            for (let x = w + 6; x >= 0; x -= 6) flat.lineTo(x, top(x / hgt) - hgt * .2);
            flat.clip();
            for (let x = 0; x < w; x += 6) {
                const y = top(x / hgt), a = (.05 + .25 * x / w) * (.45 + .55 * Math.sin(x / w * 4 + k * 1.9 - s * 1.4) ** 2);
                const g = flat.createLinearGradient(0, y, 0, y - hgt * .2);
                g.addColorStop(0, `rgba(176,184,208,${a})`); g.addColorStop(.35, `rgba(176,184,208,${a * .35})`); g.addColorStop(1, 'rgba(176,184,208,0)');
                flat.fillStyle = g; flat.fillRect(x, y - hgt * .2, 6, hgt * .2 + 6);
            }
            flat.restore();
        }
    }
    function draw() {
        if (flat) { drawFlat(); return; }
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
        start() { if (!gl && !flat && !init()) return; draw(); if (!calmMotion.matches && !frame) frame = requestAnimationFrame(loop); },
        push() { speed = 9; }
    };
})();

function setupFirstRun() {
    document.querySelectorAll('.app-name').forEach(e => { e.innerHTML = LOGO; e.setAttribute('aria-label', APP_NAME); });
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
