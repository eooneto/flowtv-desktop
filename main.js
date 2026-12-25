// main.js
const { app, BrowserWindow, session, dialog, ipcMain, net, shell } = require('electron');
const path = require('path');
const fs = require('fs');
const { autoUpdater } = require('electron-updater');
const log = require('electron-log');
require('./subtitles-main')();

// Configura o log para o auto-updater
log.transports.file.level = 'info';
autoUpdater.logger = log;

// Lógica de Configurações do Sistema
const configPath = path.join(app.getPath('userData'), 'flowtv_config.json');
let appConfig = { fullscreen: false };
try {
    if (fs.existsSync(configPath)) {
        appConfig = JSON.parse(fs.readFileSync(configPath, 'utf8'));
    }
} catch (e) {
    log.error('Erro ao carregar configurações: ' + e);
}

ipcMain.handle('get-config', () => appConfig);
ipcMain.on('save-config', (e, newConfig) => {
    appConfig = { ...appConfig, ...newConfig };
    fs.writeFileSync(configPath, JSON.stringify(appConfig));
});

// Baixa a lista M3U por aqui: muitos servidores não liberam a leitura direto da página.
ipcMain.handle('fetch-list', async (e, url) => {
    if (!/^https?:\/\//i.test(String(url))) return { ok: false };
    try {
        const r = await net.fetch(url, { signal: AbortSignal.timeout(120000) });
        if (!r.ok) return { ok: false, status: r.status };
        const parts = []; let size = 0;
        for await (const part of r.body) { size += part.length; if (size > 200e6) return { ok: false, code: 'grande' }; parts.push(part); }
        return { ok: true, text: Buffer.concat(parts).toString('utf8') };
    } catch (err) { return { ok: false }; }
});

let mainWindow;

ipcMain.on('set-fullscreen', (e, val) => {
    if (mainWindow) mainWindow.setFullScreen(!!val);
});
ipcMain.handle('is-fullscreen', () => !!mainWindow?.isFullScreen());

function createWindow() {
  mainWindow = new BrowserWindow({
    width: 1280,
    height: 720,
    fullscreen: appConfig.fullscreen, // Inicializa baseado na configuração
    icon: path.join(__dirname, 'build/icon.ico'),
    webPreferences: {
      nodeIntegration: false,
      contextIsolation: true,
      enableBlinkFeatures: 'AudioVideoTracks', // troca de áudio em arquivos com mais de uma faixa
      preload: path.join(__dirname, 'preload.js') 
    }
  });

  // Os links do passo a passo abrem no navegador da pessoa, nunca dentro do app.
  mainWindow.webContents.setWindowOpenHandler(({ url }) => {
    if (/^https:\/\/www\.(themoviedb\.org|opensubtitles\.com)(\/|$)/.test(url)) shell.openExternal(url);
    return { action: 'deny' };
  });

  // Tela cheia da janela inteira: vale do guia ao filme.
  for (const [name, on] of [['enter-full-screen', true], ['leave-full-screen', false]]) mainWindow.on(name, () => mainWindow.webContents.send('fullscreen-changed', on));

  // Remove o menu superior padrão do aplicativo
  mainWindow.setMenu(null);
  mainWindow.loadFile('index.html');
}

app.whenReady().then(() => {
  // Lógica de rede para definir o User-Agent
  session.defaultSession.webRequest.onBeforeSendHeaders((details, callback) => {
    // O OpenSubtitles exige o nome do app; o disfarce de navegador é só para a lista.
    const name = Object.keys(details.requestHeaders).find(h => h.toLowerCase() === 'user-agent') || 'User-Agent';
    const subs = /^Nite v/.test(details.requestHeaders[name]) || /^https:\/\/[^/]*\bopensubtitles\.com\//.test(details.url);
    if (!subs) details.requestHeaders[name] = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/108.0.0.0 Safari/537.36';
    callback({ requestHeaders: details.requestHeaders });
  });

  createWindow();

  // Inicia a verificação por atualizações assim que o app estiver pronto
  log.info('App iniciando, verificando por atualizações...');
  autoUpdater.checkForUpdates();

  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) {
      createWindow();
    }
  });
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') {
    app.quit();
  }
});

/* =================================================================  */
/* =================== LÓGICA DO AUTO-UPDATER ======================  */
/* =================================================================  */

autoUpdater.on('update-available', () => {
  log.info('Atualização disponível.');
});

autoUpdater.on('update-not-available', () => {
    log.info('Nenhuma atualização disponível no momento.');
});

autoUpdater.on('update-downloaded', () => {
  log.info('Atualização baixada. Mostrando diálogo para o usuário.');

  const dialogOpts = {
    type: 'info',
    buttons: ['Reiniciar Agora', 'Mais Tarde'],
    title: 'Atualização do Aplicativo',
    message: 'Uma nova versão do Nite foi baixada.',
    detail: 'Reinicie o aplicativo para aplicar as atualizações.'
  };

  dialog.showMessageBox(mainWindow, dialogOpts).then((returnValue) => {
    if (returnValue.response === 0) { // Índice 0 é o botão "Reiniciar Agora"
      log.info('Usuário aceitou a atualização. Reiniciando e instalando...');
      autoUpdater.quitAndInstall();
    }
  });
});

autoUpdater.on('error', (err) => {
  log.error('Erro no auto-updater: ' + err.message);
});

autoUpdater.on('checking-for-update', () => {
  log.info('Verificando por atualizações...');
});