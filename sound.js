// Sons do app: música e efeitos da abertura guiada, e o toque dos botões.
// Os arquivos em sons/ são criados pelo sons/gerar.py.
const sound = (() => {
    const LEVEL = { toque: .3, avancar: .4, voltar: .4, erro: .45, abrir: .65, concluir: .65 }, MUSIC = .34;
    const files = {};
    let ctx, master, music, musicOn = false, on = localStorage.getItem('sons') !== 'off';
    const read = name => new Promise((ok, no) => {
        const x = new XMLHttpRequest();
        x.open('GET', `sons/${name}.ogg`); x.responseType = 'arraybuffer';
        x.onload = () => x.response?.byteLength ? ok(x.response) : no(new Error(name)); x.onerror = no; x.send();
    });
    const load = name => files[name] ||= read(name).then(b => ctx.decodeAudioData(b)).catch(() => null);
    function ready() {
        if (!ctx) {
            ctx = new AudioContext(); master = ctx.createGain(); master.connect(ctx.destination);
            ['toque', 'avancar', 'voltar', 'erro'].forEach(load);
        }
        if (ctx.state === 'suspended') ctx.resume();
    }
    async function play(name) {
        if (!on) return;
        ready();
        const asked = ctx.currentTime, buffer = await load(name);
        // Se o arquivo demorou, um toque atrasado é pior do que nenhum.
        if (!buffer || !on || (name === 'toque' && ctx.currentTime - asked > .25)) return;
        const s = ctx.createBufferSource(), g = ctx.createGain();
        s.buffer = buffer; g.gain.value = LEVEL[name]; s.connect(g).connect(master); s.start();
    }
    const glide = (node, to, seconds) => { const t = ctx.currentTime; node.gain.cancelScheduledValues(t); node.gain.setTargetAtTime(to, t, seconds / 4); };
    async function startMusic(wait = 0) {
        musicOn = true;
        if (!on || music) return;
        ready();
        const mine = music = { gain: ctx.createGain() };
        mine.gain.gain.value = 0;
        const buffer = await load('guia');
        if (!buffer || music !== mine) return;
        const s = mine.source = ctx.createBufferSource();
        s.buffer = buffer; s.loop = true; s.connect(mine.gain).connect(master); s.start(0, 0);
        mine.gain.gain.setTargetAtTime(document.hasFocus() ? MUSIC : 0, ctx.currentTime + wait, 1.4);
    }
    function fadeMusic(seconds) {
        if (!music) return;
        const old = music; music = null;
        glide(old.gain, 0, seconds); old.source?.stop(ctx.currentTime + seconds * 2);
    }
    function set(value) {
        on = value; localStorage.setItem('sons', on ? 'on' : 'off');
        if (!on) { fadeMusic(.4); return; }
        play('toque'); if (musicOn) startMusic();
    }
    // Enquanto a pessoa busca a chave no navegador, a música espera.
    addEventListener('blur', () => { if (music) glide(music.gain, 0, 1.2); });
    addEventListener('focus', () => { if (music) glide(music.gain, MUSIC, 2.5); });
    return { play, startMusic, stopMusic(seconds = 2.5) { musicOn = false; fadeMusic(seconds); }, set, get on() { return on; }, get music() { return !!music; }, get out() { return master; } };
})();

function setupSound() {
    const paint = () => {
        $('setup-sound').innerHTML = ico(sound.on ? 'vol' : 'mute');
        $('setup-sound').setAttribute('aria-label', sound.on ? 'Desligar o som' : 'Ligar o som');
        $('sound-toggle').checked = sound.on;
    };
    $('setup-sound').onclick = () => { sound.set(!sound.on); paint(); };
    $('sound-toggle').onchange = e => { sound.set(e.target.checked); paint(); };
    paint();
    // Com vídeo tocando, os botões ficam em silêncio. Os botões do guia têm som próprio.
    document.addEventListener('click', e => {
        const b = e.target.closest('button, a[href], .focusable, .content-card, .profile-card, .channel-row, .episode-row, .nav-item');
        if (!b || b.closest('input, #player-modal') || b.dataset.sound === 'off' || !videoPlayer.paused) return;
        sound.play('toque');
    }, true);
}
