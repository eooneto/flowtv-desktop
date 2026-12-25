// Listas M3U: separa canais, filmes e séries a partir do texto da lista.
const hashOf = s => { let a = 5381, b = 52711; for (let i = 0; i < s.length; i++) { const c = s.charCodeAt(i); a = (a * 33) ^ c; b = (b * 31) ^ c; } return (a >>> 0).toString(36) + (b >>> 0).toString(36); };
const EPISODE = /^(.*?)[\s\-–|:.]*\bS(\d{1,2})\s*[.\-]?\s*E(\d{1,4})\b[\s\-–|:.]*(.*)$/i;
function parseM3u(text) {
    const movies = [], channels = [], series = new Map(), cats = { movie: new Map(), series: new Map(), live: new Map() };
    let info = null;
    const attr = (line, name) => new RegExp(`${name}="([^"]*)"`, 'i').exec(line)?.[1].trim() || '';
    const category = (kind, name) => { const n = name || 'Outros'; if (!cats[kind].has(n)) cats[kind].set(n, { category_id: `${kind}-${hashOf(n)}`, category_name: n }); return cats[kind].get(n).category_id; };
    for (const raw of text.split(/\r?\n/)) {
        const line = raw.trim();
        if (/^#EXTINF/i.test(line)) {
            // O nome vem depois da última aspa; pode ter vírgula dentro.
            const rest = line.slice(line.lastIndexOf('"') + 1), comma = rest.indexOf(',');
            info = { name: (comma > -1 ? rest.slice(comma + 1) : '').trim() || attr(line, 'tvg-name'), logo: attr(line, 'tvg-logo'), group: attr(line, 'group-title') };
        } else if (/^#EXTGRP:/i.test(line) && info) info.group = info.group || line.slice(8).trim();
        else if (line && !line.startsWith('#')) {
            const it = info; info = null;
            if (!it?.name || !/^https?:\/\//i.test(line)) continue;
            const path = line.split('?')[0], file = /\.(mp4|mkv|avi|mov|m4v|webm)$/i.exec(path), ep = EPISODE.exec(it.name);
            if ((file || /\/series\//i.test(path)) && ep) {
                const name = ep[1].trim() || it.group || it.name, key = name.toLowerCase();
                if (!series.has(key)) series.set(key, { type: 'series', series_id: 'm3u' + hashOf(key), category_id: category('series', it.group), name, tvg: { logo: it.logo }, episodes: [] });
                series.get(key).episodes.push({ id: hashOf(line), season: String(+ep[2]), episode_num: +ep[3], title: ep[4].trim(), url: line });
            } else if (file || /\/movie\//i.test(path)) movies.push({ type: 'movie', stream_id: hashOf(line), category_id: category('movie', it.group), name: it.name, tvg: { logo: it.logo }, url: line });
            else {
                // Painéis Xtream entregam o canal em TS; o mesmo canal em HLS abre no app.
                const x = /^(https?:\/\/[^/]+)\/(?:live\/)?([^/]+)\/([^/]+)\/(\d+)(?:\.ts)?$/i.exec(path);
                channels.push({ type: 'live', stream_id: hashOf(line), category_id: category('live', it.group), name: it.name, tvg: { logo: it.logo }, url: x ? `${x[1]}/live/${x[2]}/${x[3]}/${x[4]}.m3u8` : line });
            }
        }
    }
    const list = [...series.values()].map(({ episodes, ...s }) => {
        episodes.sort((a, b) => a.season - b.season || a.episode_num - b.episode_num);
        episodeCache.set(s.series_id, episodes.map(e => ({ ...e, series: s, type: 'episode', name: `${e.episode_num}. ${e.title || 'Episódio ' + e.episode_num}` })));
        return s;
    });
    return { movies, series: list, channels, cats: { movie: [...cats.movie.values()], series: [...cats.series.values()], live: [...cats.live.values()] } };
}
async function loadM3u(url) {
    const r = await electronAPI.fetchList(url);
    if (!r.ok) throw new Error(r.code === 'grande' ? 'Esta lista é grande demais.' : r.status ? `O endereço da lista respondeu com erro ${r.status}.` : 'Não consegui baixar a lista. Confira o link e a internet.');
    if (!/#EXTINF/i.test(r.text)) throw new Error('Este link não trouxe uma lista M3U.');
    const p = parseM3u(r.text);
    allMovies = p.movies; allSeries = p.series; allLive = groupLiveChannels(p.channels);
    movieCategories = p.cats.movie; seriesCategories = p.cats.series; liveCategories = p.cats.live;
}
