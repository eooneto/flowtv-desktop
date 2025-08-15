// main.js
const { app, BrowserWindow, session, dialog } = require('electron');
const path = require('path');
const { autoUpdater } = require('electron-updater');
const log = require('electron-log');

// Configura o log para o auto-updater
// Isso criará um arquivo de log que ajuda a depurar problemas de atualização
log.transports.file.level = 'info';
autoUpdater.logger = log;

// Deixa a variável da janela aqui para ser acessível globalmente
let mainWindow;

function createWindow() {
  mainWindow = new BrowserWindow({
    width: 1280,
    height: 720,
    icon: path.join(__dirname, 'build/icon.ico'),
    webPreferences: {
      nodeIntegration: false,
      contextIsolation: true,
      // Se você precisar de comunicação entre o main e o frontend, adicione um preload script
      // preload: path.join(__dirname, 'preload.js') 
    }
  });

  // Remove o menu superior padrão do aplicativo
  mainWindow.setMenu(null);
  mainWindow.loadFile('index.html');

  // A linha do DevTools foi removida para a versão de produção
  // Para depurar, você pode descomentar a linha abaixo:
  // mainWindow.webContents.openDevTools();
}

app.whenReady().then(() => {
  // Lógica de rede para definir o User-Agent
  session.defaultSession.webRequest.onBeforeSendHeaders((details, callback) => {
    details.requestHeaders['User-Agent'] = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/108.0.0.0 Safari/537.36';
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
    message: 'Uma nova versão do FlowTV foi baixada.',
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