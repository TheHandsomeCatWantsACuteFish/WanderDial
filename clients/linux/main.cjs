const {app, BrowserWindow, Menu, Tray, protocol, session} = require('electron')
const path = require('node:path')
const fs = require('node:fs')
const os = require('node:os')
const {execFile} = require('node:child_process')
const {relay} = require('./bridge.cjs')
const saveBackup = require('./backup.cjs')
const smoke = process.argv.includes('--smoke-test')
const ui = path.join(__dirname,'ui')
const files = new Set(fs.readdirSync(ui))
const types = {'.html':'text/html; charset=UTF-8','.js':'text/javascript; charset=UTF-8',
  '.css':'text/css; charset=UTF-8','.png':'image/png','.wasm':'application/wasm'}
let win, tray
app.enableSandbox()
const locale = process.env.LC_ALL || process.env.LC_MESSAGES || process.env.LANG || ''
if (/^zh([_.-]|$)/i.test(locale)) app.commandLine.appendSwitch('lang','zh-CN')
if (smoke) app.setPath('userData',fs.mkdtempSync(path.join(os.tmpdir(),'wanderdial-test-')))
protocol.registerSchemesAsPrivileged([{scheme:'wanderdial',
  privileges:{standard:true,supportFetchAPI:true,corsEnabled:true,stream:true}}])

async function handle(request) {
  const url = new URL(request.url)
  if (url.host !== 'app' || request.method !== 'GET') return new Response(null,{status:403})
  if (url.pathname === '/relay') {
    if (smoke) return require('./smoke.cjs').fixture(url,request)
    try { return await relay(url.searchParams.get('url'),request) }
    catch { return new Response(null,{status:502}) }
  }
  const name = url.pathname.slice(1)
  if (!files.has(name)) return new Response(null,{status:404})
  return new Response(await fs.promises.readFile(path.join(ui,name)),{headers:{
    'Content-Type':types[path.extname(name)] || 'application/octet-stream',
    'X-Content-Type-Options':'nosniff'
  }})
}
function restore() {
  if (!win || win.isDestroyed()) return
  if (win.isMinimized()) win.restore()
  win.show()
  win.focus()
}
function trayMenu(title) {
  if (!tray) return
  const zh = title.includes('世界之声')
  tray.setToolTip(title)
  tray.setContextMenu(Menu.buildFromTemplate([
    {label:zh ? '打开世界之声' : 'Open WanderDial',click:restore},
    {label:zh ? '停止播放' : 'Stop playback',click:() =>
      win.webContents.executeJavaScript("window.radioCommand({type:'stop'})")},
    {type:'separator'}, {label:zh ? '退出' : 'Quit',click:() => app.quit()}
  ]))
}
function minimize() {
  if (!tray) return
  // A Tray object can exist without a panel hosting its icon (e.g. GNOME).
  execFile('gdbus',['call','--session','--dest','org.kde.StatusNotifierWatcher',
    '--object-path','/StatusNotifierWatcher','--method','org.freedesktop.DBus.Properties.Get',
    'org.kde.StatusNotifierWatcher','IsStatusNotifierHostRegistered'],{timeout:1500},(err,result) => {
    if (!err && result.includes('<true>') && !win.isDestroyed() && win.isMinimized()) win.hide()
  })
}
async function start() {
  protocol.handle('wanderdial',handle)
  session.defaultSession.setPermissionCheckHandler(() => false)
  session.defaultSession.setPermissionRequestHandler((_contents,_permission,answer) => answer(false))
  session.defaultSession.on('will-download',(event,item,source) =>
    saveBackup(event,item,source,win?.webContents))
  Menu.setApplicationMenu(null)
  win = new BrowserWindow({width:1080,height:738,minWidth:760,minHeight:565,
    title:'WanderDial',icon:path.join(ui,'128.png'),backgroundColor:'#faf9f4',
    webPreferences:{contextIsolation:true,nodeIntegration:false,sandbox:true,
      backgroundThrottling:false,devTools:false}})
  win.webContents.setWindowOpenHandler(() => ({action:'deny'}))
  win.webContents.on('will-navigate',event => event.preventDefault())
  if (smoke) {
    win.webContents.setAudioMuted(true)
    win.webContents.on('console-message',event => console.log('UI:',event.message))
  }
  try {
    tray = new Tray(path.join(ui,'32.png'))
    tray.on('click',restore)
    trayMenu('WanderDial')
    win.on('page-title-updated',(_event,title) => trayMenu(title))
    win.on('minimize',minimize)
  } catch { console.warn('No tray available. Using taskbar.') }
  await win.loadURL('wanderdial://app/index.html')
  if (smoke) {
    await require('./smoke.cjs').run(win,restore)
    app.exit(0)
  }
}
if (!app.requestSingleInstanceLock()) app.quit()
else {
  app.on('second-instance',restore)
  app.on('window-all-closed',() => app.quit())
  app.whenReady().then(start).catch(error => { console.error(error); app.exit(1) })
}
