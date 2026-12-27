// Build website/build.py + clients/build-pwa.mjs first. Uses a temporary local origin.
import {chromium,webkit} from 'playwright'
import {createServer} from 'node:http'
import {createHash} from 'node:crypto'
import {gzipSync,gunzipSync} from 'node:zlib'
import {readFileSync,statSync} from 'node:fs'
import {fileURLToPath} from 'node:url'
import assert from 'node:assert/strict'

const site = fileURLToPath(new URL('../build/site/',import.meta.url))
const app = '/WanderDial/play/'
const mime = {html:'text/html; charset=utf-8',css:'text/css',wasm:'application/wasm',js:'text/javascript',
  png:'image/png',svg:'image/svg+xml',webmanifest:'application/manifest+json'}
let holdCatalog, transfers = 0, legacy = 0
const server = createServer((req,res) => {
  const path = new URL(req.url,'http://localhost').pathname
  if (path==='/live.wav') {
    const range=req.headers.range?.match(/^bytes=(\d+)-(\d*)$/)
    const start=Number(range?.[1]||0), end=Math.min(Number(range?.[2]||wave.length-1),wave.length-1)
    res.writeHead(range?206:200,{'Content-Type':'audio/wav','Content-Length':end-start+1,
      'Accept-Ranges':'bytes',...(range?{'Content-Range':'bytes '+start+'-'+end+'/'+wave.length}:{})})
    return res.end(wave.subarray(start,end+1))
  }
  const file = site + path.replace(/^\/WanderDial\//,'') + (path.endsWith('/')?'index.html':'')
  if (!path.startsWith('/WanderDial/') || !statSync(file,{throwIfNoEntry:false})?.isFile()) return res.writeHead(404).end()
  if (path.endsWith('stations.pack')) legacy++
  if (/\/web-[a-f0-9]+\.pack$/.test(path)) {
    transfers++
    if (holdCatalog) return holdCatalog(res,file)
  }
  res.writeHead(200,{'Content-Type':mime[file.split('.').pop()]||'application/octet-stream'})
  res.end(readFileSync(file))
})
await new Promise(resolve => server.listen(0,'127.0.0.1',resolve))
const origin = 'http://127.0.0.1:'+server.address().port
const player = origin+app
const capture = async (p,name) => {
  if (process.env.CAPTURE) await p.screenshot({path:site+'../'+name+'.png'})
}
// Some headless engines report every tab as visible. Exercise our real event handlers
// in that case, without implying that the test simulated iOS suspending the process.
async function backgroundSample(context,page,seconds) {
  const clock=await page.evaluate(()=>document.querySelector('audio').currentTime)
  const other=await context.newPage()
  await other.bringToFront()
  const simulated=await page.evaluate(()=>{
    if (document.hidden) return false
    for (const [key,value] of [['hidden',true],['visibilityState','hidden']])
      Object.defineProperty(document,key,{value,configurable:true})
    document.dispatchEvent(new Event('visibilitychange'))
    return true
  })
  try {
    await page.waitForFunction(t=>document.hidden && document.querySelector('audio').currentTime>t,
      clock+seconds,{polling:250,timeout:seconds*1000+11000})
    console.log('Hidden audio progress',seconds,'s, visibility event simulated:',simulated)
  } finally {
    await other.close()
    await page.bringToFront()
    if (simulated) await page.evaluate(()=>{
      delete document.hidden
      delete document.visibilityState
      document.dispatchEvent(new Event('visibilitychange'))
    })
  }
}
const wave = Buffer.alloc(44+16000*20)
wave.write('RIFF'); wave.writeUInt32LE(wave.length-8,4); wave.write('WAVEfmt ',8)
wave.writeUInt32LE(16,16); wave.writeUInt16LE(1,20); wave.writeUInt16LE(1,22)
wave.writeUInt32LE(8000,24); wave.writeUInt32LE(16000,28); wave.writeUInt16LE(2,32)
wave.writeUInt16LE(16,34); wave.write('data',36); wave.writeUInt32LE(wave.length-44,40)
// Hold back the full download until the listener is already playing a station.
// Test the actual server request count, including requests from the service worker.
async function startup(b,name) {
  const c=await b.newContext({locale:'zh-CN',isMobile:true,hasTouch:true,viewport:{width:375,height:812}})
  const p=await c.newPage()
  const errors=[]
  p.on('pageerror',e=>errors.push(e.message))
  p.setDefaultTimeout(10000)
  await p.addInitScript(()=>localStorage.setItem('wanderdial:auto','false'))
  let release
  transfers=legacy=0
  const pending=new Promise((resolve,reject)=>{
    const timer=setTimeout(()=>reject(new Error('Catalog request not received')),10000)
    timer.unref()
    holdCatalog=(res,file)=>{
      clearTimeout(timer)
      release=()=>res.end(readFileSync(file))
      resolve()
    }
  })
  try {
    await Promise.all([pending,p.goto(player)])
    await p.locator('.station').first().waitFor()
    await p.waitForFunction(()=>!!navigator.serviceWorker.controller)
    assert.equal(transfers,1)
    assert.equal(legacy,0)
    assert.deepEqual(await p.evaluate(()=>[catalog.stations.length,catalog.manifest.partial,
      typeof initSqlJs,typeof Hls]),[100,true,'undefined','undefined'])
    await capture(p,name+'-starter')
    await p.click('#star')
    await p.evaluate(src=>{state.station={...state.station,sources:[[src,'WAV',128]]}},origin+'/live.wav')
    await p.click('#play')
    await p.waitForFunction(()=>state.status==='live')
    const before=await p.evaluate(()=>{
      dispatch('sleep',{minutes:15})
      return [state.station.name,state.line,state.until,document.querySelector('audio').src]
    })
    await p.fill('#search','Jazz24')
    await p.waitForFunction(()=>results.length===1)
    release()
    await p.waitForFunction(()=>catalog.stations.length>30000)
    assert.deepEqual(await p.evaluate(()=>[state.station.name,state.line,state.until,document.querySelector('audio').src]),before)
    assert.equal(await p.evaluate(()=>state.status),'live')
    assert.equal(await p.inputValue('#search'),'Jazz24')
    assert.equal(await p.evaluate(()=>read('favorites',[]).length),1)
    await p.click('#play')
    await c.setOffline(true)
    await p.reload()
    await p.waitForFunction(()=>catalog.stations.length>30000)
    assert.equal(transfers,1)
    assert.equal(legacy,0)
    await c.setOffline(false)
    // A failed integrity check must leave the starter and saved stations usable.
    await p.evaluate(()=>cache(new Uint8Array([0]),'web'))
    holdCatalog=res=>res.end('invalid catalog')
    await p.reload()
    await p.locator('.retry-catalog').waitFor()
    assert.equal(await p.evaluate(()=>catalog.stations.length),100)
    await p.setViewportSize({width:568,height:290})
    assert.ok(await p.isVisible('.retry-catalog'))
    await p.setViewportSize({width:375,height:812})
    await p.click('[data-view=favorites]')
    assert.equal(await p.locator('.station').count(),1)
    await p.click('[data-view=discover]')
    holdCatalog=null
    await p.click('.retry-catalog')
    await p.waitForFunction(()=>catalog.stations.length>30000)
    assert.equal(transfers,3)
    assert.equal(legacy,0)
    // A browser without native HLS must load its polyfill on demand and still
    // advance to a working fallback when the playlist is broken.
    await p.evaluate(base=>{
      document.querySelector('audio').canPlayType=()=>''
      state.station={...state.station,sources:[[base+'/missing.m3u8','HLS',128],[base+'/live.wav','WAV',128]]}
      state.line=0
    },origin)
    await p.click('#play')
    await p.waitForFunction(()=>typeof Hls==='function' && state.status==='live' && state.line===1)
    await p.click('#play')
    // Newer offline packages still use the shared SQLite format. Exercise lazy
    // loading of the decoder from the service worker, without network access.
    await c.setOffline(true)
    const raw=readFileSync(site+'play/stations.pack')
    const bytes=gzipSync(gunzipSync(raw),{level:1})
    const manifest=await p.evaluate(()=>{
      window.builtCatalog=catalog
      const {schema,revision,streams,stations}=catalog.manifest
      return {schema,revision:revision+1,streams,stations}
    })
    manifest.sha256=createHash('sha256').update(bytes).digest('hex')
    manifest.bytes=bytes.length
    await p.setInputFiles('#offlineFile',{name:'test.airdial',mimeType:'application/octet-stream',
      buffer:Buffer.concat([Buffer.from(JSON.stringify(manifest)+'\n'),bytes])})
    await p.waitForFunction(hash=>catalog.manifest.sha256===hash,manifest.sha256)
    assert.ok(await p.evaluate(()=>catalog.lookup.size===builtCatalog.lookup.size &&
      catalog.stations.length===builtCatalog.stations.length && catalog.stations.every((s,i)=>{
        const old=builtCatalog.stations[i]
        return old.keywords===s.keywords && JSON.stringify(compact(old))===JSON.stringify(compact(s))
      })))
    await p.reload()
    await p.waitForFunction(hash=>catalog.manifest.sha256===hash,manifest.sha256)
    assert.deepEqual(errors,[])
    console.log(name,'one catalog transfer, early play, search, timer, retry, offline import and catalog parity passed')
  } finally {
    holdCatalog=null
    await c.close()
  }
}
async function test(engine) {
  const name=engine.name()
  const b=await engine.launch({headless:true})
  try {
    if (!process.env.LIVE_RADIO) await startup(b,name)
    const c=await b.newContext({locale:'zh-CN',isMobile:true,hasTouch:true,viewport:{width:390,height:844}})
    const page=await c.newPage()
    const errors=[]
    page.on('pageerror',err=>{errors.push(err.message);console.warn(err.message)})
    page.setDefaultTimeout(15000)
    await page.addInitScript(() => localStorage.setItem('wanderdial:auto','false'))
    // Run actual audio pause/resume against the browser, with simulated OS transport keys.
    await page.addInitScript(() => {
      window.mediaKeys = {}
      const media=navigator.mediaSession
      if (!media) return
      const bind=media.setActionHandler.bind(media)
      media.setActionHandler=(action,callback)=>{
        window.mediaKeys[action]=callback
        return bind(action,callback)
      }
    })
    await page.goto(origin+'/WanderDial/en/')
    assert.equal(await page.locator('.actions a').first().evaluate(a=>a.href),player)
    await page.setViewportSize({width:320,height:640})
    assert.ok(await page.evaluate(()=>document.body.scrollWidth<=innerWidth))
    await capture(page,name+'-site-en')
    await page.setViewportSize({width:390,height:844})
    await page.goto(origin+'/WanderDial/')
    await capture(page,name+'-site')
    assert.equal(await page.locator('.actions a').first().evaluate(a=>a.href),player)
    await page.locator('.actions a').first().click()
    await page.locator('.station').first().waitFor()
    if (!process.env.LIVE_RADIO) await page.waitForFunction(()=>!catalog.manifest.partial)
    await capture(page,name+'-home')
    const count=await page.locator('.station').count()
    assert.ok(count>0)
    const info = await page.evaluate(()=>[catalog.stations.length,catalog.manifest.stations,state.station.name,
      state.station.sources[state.line][1],!!navigator.serviceWorker,document.documentElement.lang])
    console.log(name,info)
    assert.ok((info[0]>30000 || process.env.LIVE_RADIO && info[0]===100) && info[1]>=info[0])
    assert.ok(await page.evaluate(()=>state.station.sources.some(r=>r[1]==='MP3') &&
      state.station.sources.every(r=>r[0].startsWith('https://')) && state.station.sources.length>1))
    assert.equal(info[5],'zh-CN')
    if (process.env.LIVE_RADIO && name==='chromium') {
      page.on('response',r=>{
        if (r.url().startsWith('https:')) console.log(new URL(r.url()).hostname,r.status())
      })
      const start=Date.now()
      await page.click('#play')
      // A first 'playing' event at time zero may precede real audio and buffering.
      await page.waitForFunction(()=>read('recent',[]).length && state.status==='live' &&
        document.querySelector('audio').currentTime>0.6)
      console.log('Playing past 0.6s',await page.evaluate(()=>[state.station.name,state.station.sources[state.line][1],state.line+1]), Date.now()-start,'ms')
      const tick = () => page.evaluate(()=>[state.status,state.line,document.querySelector('audio').currentTime,document.visibilityState])
      const first=await tick()
      await backgroundSample(c,page,10)
      await page.waitForFunction(()=>!catalog.manifest.partial && state.status==='live')
      const after=await tick()
      console.log('Live after 10s',after)
      assert.equal(after[1],first[1])
      assert.ok(after[2]>first[2]+10)
      await page.evaluate(()=>mediaKeys.pause())
      await page.waitForFunction(()=>state.status==='paused')
      await page.evaluate(()=>mediaKeys.play())
      await page.waitForFunction(()=>state.status==='live')
      console.log('Live after media controls',await tick())
      await page.click('#play')
      await page.click('#settings')
      for(const route of ['github','cdn']) {
        await page.selectOption('#route',route)
        await page.click('#update')
        await page.waitForFunction(()=>!activeRoute)
        console.log('Catalog',await page.locator('#checked').textContent())
        assert.equal(await page.evaluate(()=>read('lastRoute','')),route)
      }
      return
    }
    await page.waitForFunction(()=>!!navigator.serviceWorker?.controller)
    const cached=await page.evaluate(async()=>[...(await (await caches.open((await caches.keys())[0])).keys())].map(r=>r.url))
    assert.ok(!cached.some(url=>url.endsWith('.pack')) && cached.includes(player+'sql-wasm.wasm'))
    assert.ok(cached.every(url=>url.startsWith(player)))
    const manifest=await (await c.request.get(player+'app.webmanifest')).json()
    assert.equal(new URL(manifest.start_url,player).href,player)
    for(const icon of manifest.icons) assert.ok((await c.request.get(player+icon.src)).ok())
    await page.click('#installApp')
    assert.ok(await page.locator('.web-install[open]').isVisible())
    await page.click('#close')
    await page.click('#star')
    await page.click('[data-view=favorites]')
    assert.equal(await page.locator('.station').count(),1)
    await page.fill('#search','ＦＭ１０３．９')
    await page.press('#search','Enter')
    assert.equal(await page.locator('.info b').first().textContent(),'北京交通广播')
    await page.click('[data-view=discover]')
    assert.equal(await page.inputValue('#search'),'')
    await page.fill('#search','bbcworldservice')
    await page.press('#search','Enter')
    assert.equal(await page.locator('.info b').first().textContent(),'BBC World Service')
    await page.click('[data-view=favorites]')
    assert.equal(await page.inputValue('#search'),'ＦＭ１０３．９')
    await page.click('[data-view=discover]')
    assert.equal(await page.inputValue('#search'),'bbcworldservice')
    await page.fill('#search','Jazz24')
    await page.waitForFunction(()=>results.length>0 && results.length<100 && results[0].name.includes('Jazz24'))
    if (await page.evaluate(()=>!!window.visualViewport)) {
      await page.evaluate(()=>{
        Object.defineProperty(visualViewport,'height',{configurable:true,value:324})
        visualViewport.dispatchEvent(new Event('resize'))
      })
      await page.locator('#doneSearch').waitFor()
      await capture(page,name+'-keyboard')
      assert.ok(await page.locator('#list').evaluate(el=>el.getBoundingClientRect().bottom<=325))
      await page.click('#doneSearch')
      await page.evaluate(()=>{delete visualViewport.height;visualViewport.dispatchEvent(new Event('resize'))})
      await page.locator('#deck').waitFor()
    }
    await page.fill('#search','')
    await page.selectOption('#region','CN')
    assert.ok(await page.locator('#area').isVisible())
    await page.click('#settings')
    await page.selectOption('#language','en')
    await capture(page,name+'-settings')
    await page.click('#close')
    await page.selectOption('#region','HK')
    assert.equal(await page.locator('#region option:checked').textContent(),'Hong Kong, China')
    // Headless desktop builds have no display cutout. Reserve the space used by a
    // notched phone at two common landscape widths and check actual hit targets.
    await page.addStyleTag({content:`
      @media (width:812px) and (height:320px), (width:844px) and (height:390px) {
        body{padding-left:60px!important;padding-right:60px!important;padding-bottom:25px!important}
      }`})
    for (const [width,height] of [[320,460],[320,568],[375,667],[568,260],[667,320],[736,345],[812,320],[844,390],[932,430],[768,1024],[1366,820]]) {
      await page.setViewportSize({width,height})
      await page.emulateMedia({colorScheme:width===375?'dark':'light'})
      await capture(page,name+'-'+width)
      const bad=await page.evaluate(()=>['body','aside','.controls','#deck','main','nav','header','.filters'].filter(s=>{
        const e=document.querySelector(s)
        return e.scrollWidth > e.clientWidth+2
      }))
      assert.deepEqual(bad,[],name+' '+width+': '+bad.join(','))
      if (height<=500) {
        const bounds=await page.locator('#list').boundingBox()
        assert.ok(bounds.height>=90 && bounds.y+bounds.height<=height+1,name+' visible list '+width)
        const side=[812,844].includes(width)?60:0
        for(const id of ['play','line','sleep','settings','shuffle','search']) {
          const r=await page.locator('#'+id).boundingBox()
          assert.ok(r && r.x>=side && r.y>=0 && r.x+r.width<=width-side+1 && r.y+r.height<=height+1,id+' '+width)
          assert.ok(await page.locator('#'+id).evaluate(el=>{
            const box=el.getBoundingClientRect()
            return el.contains(document.elementFromPoint(box.x+box.width/2,box.y+box.height/2))
          }),id+' covered at '+width)
        }
      }
    }
    await page.setViewportSize({width:390,height:844})
    await page.click('[data-view=discover]')
    await page.click('#line')
    assert.ok(await page.locator('#options button').count()>1)
    await page.click('#close')
    await page.click('#add')
    await page.fill('#customName','Test radio')
    await page.fill('#url','http://example.org/insecure')
    await page.click('#customForm .primary')
    assert.equal(await page.locator('#toast').textContent(),'Enter a valid HTTPS stream URL')
    await page.fill('#url','https://stream.example.org/live')
    await page.click('#customForm .primary')
    assert.equal(await page.locator('.info b').first().textContent(),'Test radio')
    await page.setViewportSize({width:320,height:568})
    await page.locator('.row > button:last-child').first().click()
    await page.getByRole('button',{name:'Edit custom station'}).click()
    assert.equal(await page.inputValue('#url'),'https://stream.example.org/live')
    assert.ok(await page.locator('#choose').isHidden())
    await page.fill('#url','http://example.org/insecure')
    await page.click('#customForm .primary')
    assert.ok(await page.locator('#customForm').isVisible())
    await page.fill('#url','https://stream.example.org/updated')
    await page.fill('#customName','Updated radio')
    await page.click('#customForm .primary')
    assert.equal(await page.locator('.info b').first().textContent(),'Updated radio')
    await page.click('#add')
    assert.equal(await page.inputValue('#customName'),'')
    assert.ok(await page.locator('#choose').isVisible())
    await page.click('#close')
    await page.setViewportSize({width:390,height:844})
    {
      const formats=await page.evaluate(()=>['audio/wav','audio/mpeg','application/vnd.apple.mpegurl'].map(f=>new Audio().canPlayType(f)))
      console.log('Audio support (WAV, MP3, HLS)',formats)
      await page.evaluate(base=>{
        const s={name:'Twin',code:'',area:'',genre:'',sources:[[base+'/broken','WAV',128],[base+'/live.wav','WAV',128]]}
        insert([s])
      },origin)
      await page.locator('.station').filter({hasText:'Twin'}).click()
      await page.waitForFunction(()=>['live','failed','blocked'].includes(state.status))
      assert.deepEqual(await page.evaluate(()=>[state.status,state.line]),['live',1])
      await page.click('#play')
      await page.waitForFunction(()=>state.status==='idle')
      await page.click('[data-view=recent]')
      assert.equal(await page.locator('.station').count(),1)
      await page.locator('.station').first().click()
      await page.waitForFunction(()=>state.status==='live' && state.line===1)
      await page.click('#sleep')
      await page.fill('.timer-form input','7')
      await page.click('.timer-form button')
      await page.waitForFunction(()=>state.until>Date.now())
      const sevenMinutes=await page.evaluate(()=>state.until)
      await page.click('#sleep')
      await page.locator('.timer-grid button').nth(6).click()
      await page.waitForFunction(original=>state.until===original+900000,sevenMinutes)
      await page.click('#sleep')
      await page.locator('#options button').first().click()
      await page.waitForFunction(()=>state.until>Date.now() && state.until-Date.now()<=900000)
      const deadline=await page.evaluate(()=>state.until)
      const hadControls=await page.evaluate(()=>{
        if (mediaKeys.pause) mediaKeys.pause()
        else document.querySelector('audio').pause()
        return !!mediaKeys.play
      })
      await page.waitForFunction(()=>state.status==='paused')
      assert.equal(await page.locator('#play').getAttribute('aria-label'),'Resume')
      assert.equal(await page.evaluate(()=>state.until),deadline)
      if (hadControls) await page.evaluate(()=>mediaKeys.play())
      else await page.click('#play')
      await page.waitForFunction(()=>state.status==='live')
      await backgroundSample(c,page,1)
      assert.deepEqual(await page.evaluate(()=>[state.line,state.status,state.until]),[1,'live',deadline])
      console.log(name,'continued audio across tab switch and pause/resume, simulated media keys:',hadControls)
      await page.click('#play')
      await page.waitForFunction(()=>state.status==='idle' && !state.until)
    }
    await c.setOffline(true)
    await page.reload({waitUntil:'domcontentloaded'})
    await page.locator('.station').first().waitFor()
    await page.waitForFunction(()=>!catalog.manifest.partial)
    assert.equal(await page.locator('html').getAttribute('lang'),'en')
    await page.click('[data-view=favorites]')
    assert.equal(await page.locator('.station').count(),1)
    assert.equal(await page.locator('.info b').first().textContent(),info[2])
    await page.click('[data-view=custom]')
    assert.ok(await page.locator('.station').count()>=1)
    assert.equal(await page.evaluate(()=>read('custom',[]).find(x=>x.name==='Updated radio')?.sources[0][0]),
      'https://stream.example.org/updated')
    await page.setViewportSize({width:320,height:568})
    await page.click('#settings')
    await page.setInputFiles('#libraryFile',{name:'backup.json',mimeType:'application/json',
      buffer:readFileSync(new URL('../app/src/test/resources/backup-v1.json',import.meta.url))})
    await page.locator('.backup-counts').waitFor()
    assert.deepEqual(await page.locator('.backup-counts dd').allTextContents(),['1','1','1','3'])
    assert.ok(await page.evaluate(()=>$('panel').scrollWidth <= $('panel').clientWidth+1))
    await page.click('#options .primary')
    assert.equal(await page.evaluate(()=>read('custom',[]).find(s=>s.name==='我的音乐台')?.sources.length),2)
    assert.ok(await page.evaluate(()=>!read('custom',[]).some(s=>s.name==='Local FM')))
    assert.ok(await page.evaluate(()=>!localStorage.getItem('favorites') && !localStorage.getItem('custom')))
    assert.deepEqual(errors,[])
    console.log(name,'offline reload, language, saved data, controls and layout passed')
  } finally {await b.close()}
}
try {for(const eng of [chromium,webkit]) if(!process.env.ENGINE || eng.name()===process.env.ENGINE) await test(eng)}
finally {server.closeAllConnections();server.close()}
