// Opt-in package checks run with a disposable profile and no public radio requests.
const assert = require('node:assert/strict')
const http = require('node:http')
const fs = require('node:fs')
const {Readable} = require('node:stream')
const {setTimeout: wait} = require('node:timers/promises')
const {relay} = require('./bridge.cjs')
const manifest = Promise.withResolvers()

async function fixture(url,request) {
  const target = url.searchParams.get('url')
  // Simulate a failed primary route and the same content under a newer revision.
  if (target?.startsWith('https://cdn.jsdelivr.net/') && target.endsWith('/manifest.json'))
    return Response.json(await manifest.promise)
  if (!target?.startsWith('https://radio.invalid/')) return new Response(null,{status:503})
  const playlist = '#EXTM3U\n#EXT-X-TARGETDURATION:15\n#EXT-X-VERSION:3\n#EXTINF:15,\ntest.ts\n#EXT-X-ENDLIST\n'
  return relay(target,request,async uri => {
    const redirect = uri.pathname === '/start.m3u8'
    const body = uri.pathname === '/stream/test.ts' ? fs.readFileSync('test.ts') : Buffer.from(playlist)
    return Object.assign(Readable.from([body]),{
      statusCode:redirect ? 302 : 200,headers:{location:'/stream/radio.m3u8'}
    })
  })
}
async function run(win,restore) {
  const js = script => win.webContents.executeJavaScript(script,true)
  const until = async (expression,ms=15000) => {
    const start = Date.now()
    while (!await js(expression)) {
      if (Date.now()-start > ms) throw Error('Timed out: '+expression)
      await wait(100)
    }
  }
  await until("document.querySelectorAll('#list .station').length > 0 && catalog && !catalog.manifest.partial")
  assert.equal(await js('typeof require'), 'undefined')
  const count = await js("Number(document.getElementById('count').innerText.replace(/[^0-9]/g,''))")
  assert.ok(count > 50000, 'Unexpected bundled catalog size: '+count)
  const bundled = await js('catalog.manifest')
  manifest.resolve({...bundled,revision:bundled.revision+1})
  await until("localStorage.lastRoute && JSON.parse(localStorage.lastRoute)==='cdn'")
  assert.equal(await js('(async()=> (await cache()).manifest.revision)()'),bundled.revision+1)
  await js(`(async()=>{
    const saved = await cache()
    const header = JSON.stringify({...saved.manifest,revision:saved.manifest.revision+1})
    const file = new File([header,'\\n',saved.bytes],'test.airdial')
    await check(true,file)
  })()`)
  assert.equal(await js("JSON.parse(localStorage.lastRoute)"),'offline')
  assert.equal(await js('(async()=> (await cache()).manifest.revision)()'),bundled.revision+2)
  console.log('PASS: mirror fallback, offline import and persisted catalog')
  for (const lang of ['zh','en']) {
    const selected = await js("(()=>{ const el=document.getElementById('language'); el.value='"+lang+
      "'; el.dispatchEvent(new Event('change')); return document.documentElement.lang })()")
    assert.ok(selected.startsWith(lang))
  }
  assert.equal(await js("document.querySelector('#list .fav').click(); JSON.parse(localStorage.favorites).length"),1)
  await js("document.getElementById('search').value='jazz';document.getElementById('search').dispatchEvent(new Event('input'))")
  await until("document.querySelector('#list .station')?.innerText.toLowerCase().includes('jazz')")
  console.log('PASS: '+count+' stations, language, favorites, search, isolated renderer')
  const wav = Buffer.alloc(44+16000*20)
  wav.write('RIFF'); wav.writeUInt32LE(wav.length-8,4); wav.write('WAVEfmt ',8)
  wav.writeUInt32LE(16,16); wav.writeUInt16LE(1,20); wav.writeUInt16LE(1,22)
  wav.writeUInt32LE(8000,24); wav.writeUInt32LE(16000,28); wav.writeUInt16LE(2,32)
  wav.writeUInt16LE(16,34); wav.write('data',36); wav.writeUInt32LE(wav.length-44,40)
  const server = http.createServer((req,res) => {
    if (req.url === '/stall') return
    res.writeHead(200,{'Content-Type':'audio/wav','Content-Length':wav.length})
    res.end(wav)
  })
  await new Promise(resolve => server.listen(0,'127.0.0.1',resolve))
  const base = 'http://127.0.0.1:'+server.address().port
  const play = sources => js('window.radioCommand('+JSON.stringify({type:'play',volume:0.4,
    station:{code:'',area:'',genre:'',name:'Test',sources}})+')')
  const state = "window.radioCommand({type:'state'})"
  const start = Date.now()
  await play([[base+'/stall','WAV',0],[base+'/live','WAV',0]])
  await until(state+".status==='live' && "+state+".line===1")
  assert.equal(await js('navigator.mediaSession.metadata.title'),'Test')
  assert.ok(await js("navigator.mediaSession.metadata.artwork[0].src.startsWith('data:image/png')"))
  console.log('PASS: automatic failover and audio playback after '+(Date.now()-start)+' ms')
  win.minimize()
  await wait(1300)
  assert.ok(win.isMinimized() || !win.isVisible())
  assert.equal(await js(state+'.status'),'live')
  restore()
  await js("window.radioCommand({type:'sleep',minutes:0.01})")
  await until(state+".status==='idle'")
  server.closeAllConnections()
  server.close()
  console.log('PASS: background playback, restore and sleep timer')
  await play([['https://radio.invalid/start.m3u8','HLS',0]])
  await until(state+".status==='live'")
  await js("window.radioCommand({type:'stop'})")
  console.log('PASS: HLS redirect, relative segment and AAC playback')
}
module.exports = {run,fixture}
