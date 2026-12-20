// Build website/build.py + clients/build-pwa.mjs first. Uses a temporary local origin.
import {chromium,webkit} from 'playwright'
import {createServer} from 'node:http'
import {readFileSync,statSync} from 'node:fs'
import {fileURLToPath} from 'node:url'
import assert from 'node:assert/strict'

const site = fileURLToPath(new URL('../build/site/',import.meta.url))
const app = '/WanderDial/play/'
const mime = {html:'text/html; charset=utf-8',css:'text/css',wasm:'application/wasm',js:'text/javascript',
  png:'image/png',svg:'image/svg+xml',webmanifest:'application/manifest+json'}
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
  res.writeHead(200,{'Content-Type':mime[file.split('.').pop()]||'application/octet-stream'})
  res.end(readFileSync(file))
})
await new Promise(resolve => server.listen(0,'127.0.0.1',resolve))
const origin = 'http://127.0.0.1:'+server.address().port
const player = origin+app
const capture = async (p,name) => {
  if (process.env.CAPTURE) await p.screenshot({path:site+'../'+name+'.png'})
}
const wave = Buffer.alloc(44+16000*20)
wave.write('RIFF'); wave.writeUInt32LE(wave.length-8,4); wave.write('WAVEfmt ',8)
wave.writeUInt32LE(16,16); wave.writeUInt16LE(1,20); wave.writeUInt16LE(1,22)
wave.writeUInt32LE(8000,24); wave.writeUInt32LE(16000,28); wave.writeUInt16LE(2,32)
wave.writeUInt16LE(16,34); wave.write('data',36); wave.writeUInt32LE(wave.length-44,40)
async function test(engine) {
  const name=engine.name()
  const b=await engine.launch({headless:true})
  try {
    const c=await b.newContext({locale:'zh-CN',isMobile:true,hasTouch:true,viewport:{width:390,height:844}})
    const page=await c.newPage()
    const errors=[]
    page.on('pageerror',err=>{errors.push(err.message);console.warn(err.message)})
    page.setDefaultTimeout(15000)
    await page.addInitScript(() => localStorage.setItem('wanderdial:auto','false'))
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
    await capture(page,name+'-home')
    const count=await page.locator('.station').count()
    assert.ok(count>0)
    const info = await page.evaluate(()=>[catalog.stations.length,catalog.manifest.stations,state.station.name,
      state.station.sources[state.line][1],!!navigator.serviceWorker,document.documentElement.lang])
    console.log(name,info)
    assert.ok(info[0]>30000 && info[1]>=info[0])
    assert.ok(await page.evaluate(()=>state.station.sources.some(r=>r[1]==='MP3') &&
      state.station.sources.every(r=>r[0].startsWith('https://')) && state.station.sources.length>1))
    assert.equal(info[5],'zh-CN')
    if (process.env.LIVE_RADIO && name==='chromium') {
      page.on('response',r=>{
        if (r.url().startsWith('https:')) console.log(new URL(r.url()).hostname,r.status())
      })
      const start=Date.now()
      await page.click('#play')
      await page.waitForFunction(()=>state.status==='live')
      await page.waitForFunction(()=>read('recent',[]).length && state.status==='live')
      console.log('Live station',await page.evaluate(()=>[state.station.name,state.station.sources[state.line][1],state.line+1]), Date.now()-start,'ms')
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
    assert.ok(cached.includes(player+'stations.pack') && cached.includes(player+'sql-wasm.wasm'))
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
    await page.click('[data-view=discover]')
    await page.fill('#search','Jazz24')
    await page.waitForFunction(()=>results.length>0 && results.length<100 && results[0].name.includes('Jazz24'))
    await page.fill('#search','')
    await page.selectOption('#region','CN')
    assert.ok(await page.locator('#area').isVisible())
    await page.click('#settings')
    await page.selectOption('#language','en')
    await capture(page,name+'-settings')
    await page.click('#close')
    await page.selectOption('#region','HK')
    assert.equal(await page.locator('#region option:checked').textContent(),'Hong Kong, China')
    for (const [width,height] of [[320,568],[375,667],[844,390],[768,1024],[1366,820]]) {
      await page.setViewportSize({width,height})
      await page.emulateMedia({colorScheme:width===375?'dark':'light'})
      await capture(page,name+'-'+width)
      const bad=await page.evaluate(()=>['body','aside','.controls','#deck','main','nav','header','.filters'].filter(s=>{
        const e=document.querySelector(s)
        return e.scrollWidth > e.clientWidth+2
      }))
      assert.deepEqual(bad,[],name+' '+width+': '+bad.join(','))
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
      await page.locator('#options button').first().click()
      await page.waitForFunction(()=>state.until>Date.now())
      await page.click('#play')
      await page.waitForFunction(()=>state.status==='idle' && !state.until)
    }
    await c.setOffline(true)
    await page.reload({waitUntil:'domcontentloaded'})
    await page.locator('.station').first().waitFor()
    assert.equal(await page.locator('html').getAttribute('lang'),'en')
    await page.click('[data-view=favorites]')
    assert.equal(await page.locator('.station').count(),1)
    assert.equal(await page.locator('.info b').first().textContent(),info[2])
    await page.click('[data-view=custom]')
    assert.ok(await page.locator('.station').count()>=1)
    assert.deepEqual(errors,[])
    console.log(name,'offline reload, language, saved data, controls and layout passed')
  } finally {await b.close()}
}
try {for(const eng of [chromium,webkit]) if(!process.env.ENGINE || eng.name()===process.env.ENGINE) await test(eng)}
finally {server.closeAllConnections();server.close()}
