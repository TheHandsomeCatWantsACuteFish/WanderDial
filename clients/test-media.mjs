// Load the extension's real audio page without a popup. Stub only audio output
// and the OS key surface. Catalog reads and runtime messages use the built files.
import {chromium} from 'playwright'
import {readFileSync} from 'node:fs'
import {fileURLToPath} from 'node:url'
import assert from 'node:assert/strict'

const version = JSON.parse(readFileSync(new URL('package.json',import.meta.url))).version
const ext = fileURLToPath(new URL('../out/WanderDial-Chrome-Edge-'+version,import.meta.url))
const ctx = await chromium.launchPersistentContext('',{offline:true,headless:true,
  channel:process.env.TEST_CHANNEL || 'chromium',
  args:['--mute-audio','--load-extension='+ext,'--disable-extensions-except='+ext]})
try {
  const worker = ctx.serviceWorkers()[0] || await ctx.waitForEvent('serviceworker',{timeout:12000})
  const player = await ctx.newPage()
  const errors = []
  player.on('pageerror',e=>errors.push(e.message))
  await player.addInitScript(()=>{
    window.keys = {}
    Object.defineProperty(navigator,'mediaSession',{value:{setActionHandler(name,fn){keys[name]=fn}}})
    window.Audio = class {
      currentTime = 0
      play(){ this.onplaying(); return Promise.resolve() }
      pause(){}
      removeAttribute(){}
      load(){}
    }
  })
  await player.goto(new URL('audio.html',worker.url()).href)
  await player.evaluate(()=>{ Hls.isSupported = () => false })
  const send = (type,extra={})=>worker.evaluate(command=>chrome.runtime.sendMessage({to:'player',command}),{type,...extra})
  const press = name=>player.evaluate(name=>keys[name](),name)
  const state = ()=>send('state')
  const stations = ['One','Two','Three'].map(name=>({name,code:'',area:'',genre:'',
    sources:[['https://example.org/'+name,'MP3',0]]}))
  stations[1].sources.push(['https://example.org/alternate','MP3',0])
  await player.evaluate(rows=>{
    saveLibrary({custom:rows,recent:[{...rows[1],lastLine:1}]})
  },stations)
  const queue = {view:'custom',keys:stations.map(s=>s.sources[0][0])}
  await send('play',{station:stations[0],line:0,volume:0,queue})
  const deadline = (await send('sleep',{minutes:7})).until
  await press('nexttrack')
  assert.equal((await state()).station.name,'Two')
  assert.equal((await state()).line,1)
  assert.equal((await state()).until,deadline)
  await press('pause')
  await press('nexttrack')
  assert.equal((await state()).station.name,'Two')
  assert.equal((await state()).status,'paused')
  await press('play')
  assert.equal((await state()).until,deadline)
  await press('previoustrack')
  assert.equal((await state()).station.name,'One')
  await press('previoustrack')
  assert.equal((await state()).station.name,'Three')
  await player.evaluate(()=>saveLibrary({custom:read('custom',[]).slice(1)}))
  await press('nexttrack')
  assert.equal((await state()).station.name,'Two')
  assert.equal(await player.evaluate(()=>typeof loadCatalog),'undefined')
  console.log('Extension media keys keep list order, last working stream, timer and skip deleted stations')

  const discover = {view:'discover',region:'CN',area:'',genre:'全部',query:'CNR',revision:1}
  await send('play',{station:stations[0],volume:0,queue:discover})
  await player.evaluate(async()=>{
    const pending = keys.nexttrack()
    keys.pause()
    await pending
  })
  assert.equal((await state()).station.name,'One')
  assert.equal((await state()).status,'paused')
  await press('play')
  const names = await player.evaluate(async q=>(await backgroundStations(q)).slice(0,4).map(s=>s.name),discover)
  assert.ok(names.length>=3)
  await press('nexttrack')
  assert.equal((await state()).station.name,'CNR-3 音乐之声')
  await player.evaluate(()=>Promise.all([keys.nexttrack(),keys.nexttrack()]))
  assert.equal((await state()).station.name,names[2])
  await press('previoustrack')
  assert.equal((await state()).station.name,names[1])
  assert.equal((await state()).until,deadline)
  await press('stop')
  await press('nexttrack')
  await press('play')
  assert.equal((await state()).status,'idle')
  assert.equal((await state()).until,0)
  assert.deepEqual(errors,[])
  console.log('Filtered catalog media keys, rapid presses, pause during lookup and stop guards passed')
} finally { await ctx.close() }
