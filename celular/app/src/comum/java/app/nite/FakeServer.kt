package app.nite

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest

private fun b(s: String): String = java.util.Base64.getEncoder().encodeToString(s.toByteArray())

/** Lista, TMDB e OpenSubtitles de mentira, para testar sem conta nem chave. */
class FakeServer(private val art: Map<String, String> = emptyMap(), private val media: ((String) -> ByteArray?)? = null) : Dispatcher() {
    val agents = java.util.Collections.synchronizedList(ArrayList<String>())
    private val movies = listOf("Interestelar (2014)", "Duna (2021)", "Oppenheimer (2023)", "Batman (2022)", "Gravidade (2013)", "Coringa (2019)", "Matrix (1999)", "Blade Runner 2049", "O Cavaleiro das Trevas (2008)", "A Origem (2010)", "Mad Max (2015)", "Alien (1979)")
    private val series = listOf("The Last of Us", "Dark", "Ruptura", "The Boys")
    private fun json(s: String, code: Int = 200) = MockResponse(code = code, body = s)
    override fun dispatch(request: RecordedRequest): MockResponse {
        val u = request.url; val path = u.encodedPath; fun q(n: String) = u.queryParameter(n).orEmpty()
        if (path.startsWith("/subs")) {
            agents += request.headers["User-Agent"].orEmpty()
            if (request.headers["Api-Key"] != "boa") return json("{}", 401)
            fun sub(id: Int, l: String) = """{"attributes":{"language":"$l","download_count":$id,"release":"Matrix.1999.1080p","files":[{"file_id":$id,"file_name":"a.srt"}]}}"""
            return if (path.endsWith("/download")) json("""{"link":"http://${request.headers["Host"]}/a.srt","remaining":4}""") else json("""{"data":[${sub(9, "en")},${sub(7, "pt-BR")}]}""")
        }
        if (path == "/a.srt") return json("1\n00:00:00,000 --> 00:59:00,000\nExemplo de legenda na tela\n")
        if (path.startsWith("/tmdb")) return tmdb(path.removePrefix("/tmdb/"), q("query"))
        if (path.startsWith("/arte/")) return java.io.File(System.getenv("NITE_ARTE") ?: "", path.substringAfterLast('/')).takeIf { it.isFile }?.let { MockResponse.Builder().body(okio.Buffer().write(it.readBytes())).build() } ?: json("", 404)
        if (media != null && Regex("^/(movie|series|live)/").containsMatchIn(path)) {
            val name = path.substringAfterLast('/'); val f = when { name == "100.m3u8" -> "canal.m3u8"; name == "101.m3u8" -> null; path.startsWith("/live/") && name.endsWith(".ts") -> if (name == "101.ts") "canal0.ts" else name; name.endsWith("mp4") -> "filme.mp4"; else -> null }
            val all = f?.let(media) ?: return json("", 404); val r = Regex("bytes=(\\d+)-(\\d*)").find(request.headers["Range"].orEmpty())
            val from = r?.groupValues?.get(1)?.toInt() ?: 0; val to = r?.groupValues?.get(2)?.toIntOrNull() ?: all.lastIndex
            if (from > all.lastIndex) return json("", 416)
            return MockResponse.Builder().code(if (r != null) 206 else 200).body(okio.Buffer().write(all, from, to - from + 1)).addHeader("Accept-Ranges", "bytes").apply { if (r != null) addHeader("Content-Range", "bytes $from-$to/${all.size}") }.build()
        }
        if (path != "/player_api.php") return json("", 404)
        if (q("password") != "p") return json("""{"user_info":{"auth":0}}""")
        return json(when (q("action")) {
            "" -> """{"user_info":{"auth":1,"status":"Active"}}"""
            "get_vod_categories" -> """[{"category_id":"1","category_name":"Lançamentos"},{"category_id":"2","category_name":"Ficção científica"},{"category_id":"3","category_name":"Animação infantil"}]"""
            "get_series_categories" -> """[{"category_id":"5","category_name":"Séries"}]"""
            "get_live_categories" -> """[{"category_id":"8","category_name":"Filmes"},{"category_id":"9","category_name":"Esportes"}]"""
            "get_vod_streams" -> movies.mapIndexed { i, n -> """{"stream_id":${i + 1},"name":"$n","stream_icon":"${art[clean(n)].orEmpty()}","category_id":"${i % 2 + 1}","container_extension":"mp4","added":"${1700000000 + i}"}""" }.joinToString(",", "[", "]")
            "get_series" -> series.mapIndexed { i, n -> """{"series_id":${i + 50},"name":"$n","cover":"${art[clean(n)].orEmpty()}","category_id":"5","backdrop_path":[],"last_modified":"1700000000"}""" }.joinToString(",", "[", "]")
            "get_live_streams" -> listOf("Cine Mais FHD", "Cine Mais HD", "Cine Mais SD", "Cine Ação HD", "Cine Noite FHD", "Arena Esportes HD", "Notícias 24h").mapIndexed { i, n -> """{"stream_id":${i + 100},"name":"$n","stream_icon":"","category_id":"${if (i < 5) 8 else 9}"}""" }.joinToString(",", "[", "]")
            "get_series_info" -> """{"info":{"plot":"Uma série."},"episodes":{"1":[${(1..3).joinToString(",") { """{"id":"9$it","episode_num":$it,"title":"The Last of Us S01E0$it","container_extension":"mp4","info":{"duration_secs":3300}}""" }}],"2":[{"id":"99","episode_num":1,"title":"Dias futuros","container_extension":"mp4"}]}}"""
            "get_vod_info" -> """{"info":{"plot":"Sinopse da própria lista.","cast":"Ana Lima, Rui Costa","genre":"Drama"}}"""
            "get_short_epg" -> { val n = System.currentTimeMillis() / 1000; """{"epg_listings":[{"title":"${b("Gravidade")}","start_timestamp":"${n - 2000}","stop_timestamp":"${n + 3000}"},{"title":"${b("Interestelar")}","start_timestamp":"${n + 3000}","stop_timestamp":"${n + 9000}"}]}""" }
            else -> "[]"
        })
    }
    private fun tmdb(path: String, query: String): MockResponse {
        fun row(n: String, id: Int) = """{"id":$id,"title":"$n","name":"$n","overview":"Vinte anos depois do colapso, um contrabandista cruza o país com a garota que pode ser a cura.","backdrop_path":"${art["fundo " + clean(n)].orEmpty()}","poster_path":"${art[clean(n)].orEmpty()}"}"""
        val all = (movies + series).map { it.replace(Regex(" \\(\\d+\\)"), "") }
        return json(when {
            path.startsWith("search") -> """{"results":[${all.filter { clean(it) == query }.joinToString { row(it, all.indexOf(it) + 1) }}]}"""
            path.endsWith("now_playing") -> """{"results":[${listOf("Interestelar", "Batman").joinToString { row(it, all.indexOf(it) + 1) }}]}"""
            path == "movie/popular" -> """{"results":[${all.take(8).joinToString { row(it, all.indexOf(it) + 1) }}]}"""
            path == "tv/popular" -> """{"results":[${series.joinToString { row(it, all.indexOf(it) + 1) }}]}"""
            path.contains("/season/") -> """{"episodes":[${(1..3).joinToString { """{"episode_number":$it,"name":"${listOf("Quando estiver perdido na escuridão", "Infectados", "Muito, muito tempo")[it - 1]}","overview":"Joel e Ellie seguem viagem.","still_path":""}""" }}]}"""
            path.startsWith("movie/") || path.startsWith("tv/") -> { val n = all.getOrElse(path.substringAfter('/').toInt() - 1) { "?" }; val tv = path.startsWith("tv")
                row(n, 1).dropLast(1) + ""","release_date":"${if (tv) "" else "2022-01-01"}","first_air_date":"2023-01-01","vote_average":8.6,${if (tv) """"number_of_seasons":2""" else """"runtime":152"""},"genres":[{"name":"Drama"}],"${if (tv) "aggregate_credits" else "outros"}":{"cast":[{"name":"Pedro Pascal","profile_path":"${art[clean("The Last of Us")].orEmpty().ifEmpty { "/x.jpg" }}","roles":[{"character":"Joel / Pai"}]}]},"credits":{"cast":[{"name":"Pedro Pascal","character":"Joel"},{"name":"Bella Ramsey","character":"Ellie"},{"name":"Anna Torv","character":"Tess"}]},"recommendations":{"results":[${all.take(5).joinToString { row(it, 1) }}]},"images":{"logos":[${if (n == "The Last of Us" && art["logo"] != null) """{"iso_639_1":"en","file_path":"${art["logo"]}"}""" else ""}]},"videos":{"results":[{"site":"YouTube","type":"Trailer","key":"x"}]}}""" }
            else -> "{}"
        })
    }
}
