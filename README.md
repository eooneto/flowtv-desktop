<div align="center">

<img src="docs/capa.jpg" alt="Nite no computador e no celular" width="100%">

# Nite

**A sua lista IPTV, com cara de cinema.**

Player para Windows, Android e Android TV, em português, sem anúncios e sem cadastro.

[Baixar](https://github.com/eooneto/flowtv-desktop/releases) · [Como começar](#como-começar) · [Privacidade](#privacidade) · [Para desenvolvedores](#para-desenvolvedores)

</div>

> O Nite é só o player. Ele não vende, não indica e não traz canais, filmes ou listas. Você usa a lista do seu provedor e responde pelo conteúdo dela.

## O que ele faz

- **Filmes, séries e TV ao vivo** a partir de login Xtream (usuário e senha) ou link M3U.
- **Capas, sinopses, elenco e trailers**, com destaque na tela inicial.
- **Legendas para filmes e séries**: busque na internet ou abra um arquivo seu (`.srt`, `.vtt` ou `.zip`). Dá para ajustar tamanho e atraso.
- **Continue assistindo** de onde parou, favoritos e próximo episódio.
- **Perfis** com avatar: doze desenhos do Nite ou personagens de filmes e séries. Tem perfil infantil.
- **Canais organizados**: versões FHD, HD e SD do mesmo canal viram um só, com a programação do momento.
- **Player completo**: áudio, velocidade, formato da tela, timer para dormir e janela flutuante.

## No computador

<img src="docs/pc-player.jpg" alt="Player com painel de legendas" width="100%">

| | |
|---|---|
| <img src="docs/pc-filmes.jpg" alt="Filmes por categoria"> | <img src="docs/pc-serie.jpg" alt="Página de uma série"> |
| <img src="docs/pc-aovivo.jpg" alt="Canais ao vivo com programação"> | <img src="docs/pc-guia.jpg" alt="Primeira abertura"> |

Funciona com mouse, teclado e controle. `F11` põe o app inteiro em tela cheia.

## Na TV

<img src="docs/tv.jpg" alt="Telas do Nite na TV" width="100%">

É o mesmo `.apk` do celular: ele percebe que está em uma TV com Android 8 ou mais novo e muda de formato. Tudo funciona pelo controle remoto. Segure **OK** em uma capa para abrir o menu do título. No vídeo, com os botões escondidos, esquerda e direita pulam 10 segundos. Nos canais, cima e baixo trocam de canal e a esquerda abre a lista.

## No celular

<img src="docs/celular.jpg" alt="Telas do Nite no Android" width="100%">

Feito para Android 8 ou mais novo. No player, deslize à esquerda para o brilho e à direita para o volume e toque duas vezes para avançar ou voltar.

## Como começar

1. **Baixe** a versão mais recente em [Releases](https://github.com/eooneto/flowtv-desktop/releases). É o `.exe` para Windows e o `.apk` para Android.
2. **Instale.** O Windows e o Android podem avisar que o app não vem de uma loja. No Windows, use "Mais informações" e "Executar assim mesmo". No Android, permita a instalação por essa fonte.
3. **Siga o guia** da primeira abertura. Só a lista é obrigatória:

| Passo | Para que serve | Precisa? |
|---|---|---|
| Chave do [TMDB](https://www.themoviedb.org/settings/api) | Capas, sinopses e elenco. É grátis para uso pessoal. | Opcional |
| Chave do [OpenSubtitles](https://www.opensubtitles.com/pt) | Buscar legendas dentro do app. | Opcional |
| Sua lista | Usuário, senha e endereço do provedor, ou link M3U. | Sim |

As chaves podem ser colocadas ou trocadas depois, nas configurações.

## Privacidade

- O Nite não tem servidor próprio, conta nem coleta de dados.
- O app fala com o seu provedor, com o TMDB e o OpenSubtitles se você configurar as chaves, e com o GitHub para procurar atualizações no PC.
- Lista, perfis e chaves ficam no seu aparelho.
- Este repositório não contém nenhuma chave. Cada pessoa usa a sua.

## Para desenvolvedores

```
/            app de Windows (Electron, HTML, CSS e JavaScript)
celular/     app de Android e Android TV (Kotlin, Jetpack Compose e Media3)
docs/        imagens deste leia-me
.github/     testes e geração dos instaladores
```

**Windows**, com Node.js 22 ou mais novo:

```bash
npm ci
```
```bash
npm start
```

**Android**, com JDK 21 e o SDK do Android:

```bash
cd celular && ./gradlew :app:assembleDebug
```
```bash
cd celular && ./gradlew :app:testDebugUnitTest
```

Achou um problema? Abra uma [issue](https://github.com/eooneto/flowtv-desktop/issues) contando o que aconteceu e qual a versão do seu sistema. **Nunca publique o endereço, o usuário ou a senha da sua lista.**

## Créditos e licença

- App de Windows: licença ISC.
- App de Android: [GPL 3.0](celular/LICENSE), porque usa o [decodificador FFmpeg do Jellyfin](https://github.com/jellyfin/jellyfin-androidx-media), que tem essa licença.
- Este produto usa a API do TMDB, mas não é endossado nem certificado pelo TMDB.
- Legendas fornecidas pelo OpenSubtitles.
- Os filmes e séries nas imagens acima aparecem só como demonstração. Títulos e artes pertencem aos seus donos, e o Nite não tem ligação com eles.
