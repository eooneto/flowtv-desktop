const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('electronAPI', {
    setFullscreen: (val) => ipcRenderer.send('set-fullscreen', val),
    isFullscreen: () => ipcRenderer.invoke('is-fullscreen'),
    onFullscreen: (fn) => ipcRenderer.on('fullscreen-changed', (e, on) => fn(on)),
    getConfig: () => ipcRenderer.invoke('get-config'),
    saveConfig: (config) => ipcRenderer.send('save-config', config),
    fetchList: (url) => ipcRenderer.invoke('fetch-list', url),
    subs: {
        status: () => ipcRenderer.invoke('subs-status'),
        save: (account) => ipcRenderer.invoke('subs-save', account),
        search: (query) => ipcRenderer.invoke('subs-search', query),
        download: (file) => ipcRenderer.invoke('subs-download', file),
        open: () => ipcRenderer.invoke('subs-open')
    }
});
