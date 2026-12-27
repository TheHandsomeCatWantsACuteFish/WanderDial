// Real audio decode in a muted, temporary extension profile. No public station needed.
import {chromium} from 'playwright'
import {fileURLToPath} from 'node:url'
import {readFileSync} from 'node:fs'
import {createServer} from 'node:http'
import assert from 'node:assert/strict'

const version = JSON.parse(readFileSync(new URL('package.json',import.meta.url))).version
const ext = fileURLToPath(new URL('../out/WanderDial-Chrome-Edge-'+version,import.meta.url))
const ctx = await chromium.launchPersistentContext('', {
  channel:process.env.TEST_CHANNEL || 'chromium',headless:true,
  args:['--mute-audio','--load-extension='+ext,'--disable-extensions-except='+ext]
})
// Keep the fixture running through several full catalog reloads on slower machines.
const wave = Buffer.alloc(44 + 16000 * 120)
wave.write('RIFF')
wave.writeUInt32LE(wave.length-8,4)
wave.write('WAVEfmt ',8)
wave.writeUInt32LE(16,16)
wave.writeUInt16LE(1,20)
wave.writeUInt16LE(1,22)
wave.writeUInt32LE(8000,24)
wave.writeUInt32LE(16000,28)
wave.writeUInt16LE(2,32)
wave.writeUInt16LE(16,34)
wave.write('data',36)
wave.writeUInt32LE(wave.length-44,40)
for (let i=44;i<wave.length;i+=2) wave.writeInt16LE(Math.round(Math.sin(i*.17)*300),i)
const hits = []
let releaseAudio
const waitForClose = new Promise(resolve => { releaseAudio = resolve })
const server = createServer(async (req,res) => {
  hits.push(req.url)
  if (req.url === '/broken') return res.writeHead(404).end()
  if (req.url === '/delayed') await waitForClose
  res.writeHead(200,{'Content-Type':'audio/wav','Cache-Control':'no-store','Content-Length':wave.length})
  res.end(wave)
})
try {
  await new Promise(resolve => server.listen(0,'127.0.0.1',resolve))
  const base = 'http://127.0.0.1:'+server.address().port
  const worker = ctx.serviceWorkers()[0] || await ctx.waitForEvent('serviceworker',{timeout:12000})
  const url = new URL('popup.html',worker.url()).href
  const page = await ctx.newPage()
  await page.addInitScript(() => {
    localStorage.setItem('auto','false')
    if (sessionStorage.getItem('testedPreview')) return
    sessionStorage.setItem('testedPreview','1')
    const resume = new Promise(resolve => { window.releasePack = resolve })
    const original = window.fetch
    window.fetch = async (...args) => {
      if (args[0] === 'stations.pack') await resume
      return original(...args)
    }
  })
  await page.goto(url)
  await page.locator('.station').first().waitFor()
  assert.deepEqual(await page.evaluate(() => [catalog.manifest.partial,catalog.stations.length]),[true,100])
  await page.evaluate(base => {
    const station = custom('Local FM',base+'/broken')
    station.sources.push([base+'/good','WAV',128])
    insert([station,custom('Next FM',base+'/next')])
  },base)
  const live = async name => {
    try {
      await page.waitForFunction(name => state.station?.name === name && state.status === 'live',name,{timeout:15000})
    } catch (error) {
      console.error('Expected live station',name,'UI and player state',await page.evaluate(async () =>
        [state,await chrome.runtime.sendMessage({to:'player',command:{type:'state'}})]),hits)
      throw error
    }
  }
  await page.locator('.station').first().click()
  await live('Local FM')
  assert.ok(hits.includes('/broken'))
  assert.equal(await page.locator('#streamPosition').textContent(),'2/2')
  const history = () => page.evaluate(() => read('recent',[]).map(s => [s.name,s.lastLine]))
  assert.deepEqual(await history(),[['Local FM',1]])
  await page.click('#star')
  const before = hits.length
  await page.evaluate(() => window.releasePack())
  await page.waitForFunction(() => !catalog.manifest.partial)
  assert.deepEqual(await page.evaluate(() => [state.status,state.station.name,state.line]),['live','Local FM',1])
  assert.deepEqual(await history(),[['Local FM',1]])
  console.log('Popup playback during catalog load and uninterrupted handover OK')
  await page.locator('.station').first().click()
  await page.waitForTimeout(450)
  assert.equal(hits.length,before)
  await page.click('#next')
  await live('Next FM')
  await page.click('#play')
  await page.waitForFunction(() => state.status === 'idle')
  await page.reload()
  await page.locator('.station').first().waitFor()
  await page.waitForFunction(() => !catalog.manifest.partial)
  await page.click('[data-view=favorites]')
  hits.length = 0
  await page.locator('.station').first().click()
  await live('Local FM')
  assert.equal(hits[0],'/good')
  assert.ok(!hits.includes('/broken'))
  assert.deepEqual(await history(),[['Local FM',1],['Next FM',0]])
  await page.click('#line')
  await page.locator('#options button').first().click()
  await page.waitForFunction(() => state.line === 0 || state.status === 'loading')
  await live('Local FM')
  assert.ok(hits.includes('/broken'))
  assert.equal(await page.locator('#streamPosition').textContent(),'2/2')
  console.log('Audio decode, fallback, favorite replay after reload, manual override and no restart OK')
  await page.click('#sleep')
  const input = page.locator('.timer-form input')
  await input.fill('241')
  await input.press('Enter')
  assert.ok(await input.isVisible())
  assert.equal(await page.evaluate(()=>state.until),0)
  await input.fill('7')
  await input.press('Enter')
  await page.waitForFunction(()=>state.until>Date.now())
  const deadline = await page.evaluate(()=>state.until)
  assert.ok(deadline - Date.now() > 6*60000 && deadline - Date.now() <= 7*60000)
  await page.click('#sleep')
  await page.locator('.timer-grid button').nth(6).click()
  await page.waitForFunction(d=>state.until===d+900000,deadline)
  await page.reload()
  await page.waitForFunction(d=>state.until===d+900000,deadline)
  await page.click('#sleep')
  await page.locator('.timer-grid button').last().click()
  await page.waitForFunction(()=>state.until===0)
  assert.equal(await page.evaluate(()=>state.status),'live')
  console.log('Custom sleep timer, validation, extension, reopening and cancellation OK')

  const openEditor = async tab => {
    await tab.click('[data-view=custom]')
    await tab.locator('.row > button:last-child').first().click()
    await tab.locator('#options button').nth(-2).click()
    await tab.locator('#customName').waitFor()
  }
  const other = await ctx.newPage()
  await other.goto(new URL('index.html',url).href)
  await other.waitForFunction(() => !catalog?.manifest.partial && state.status === 'live')
  await openEditor(other)
  await openEditor(page)
  assert.equal(await page.inputValue('#customName'),'Local FM')
  assert.equal(await page.inputValue('#url'),base+'/broken')
  const requests = hits.length
  await page.fill('#url',base+'/next')
  await page.click('#customForm .primary')
  assert.ok(await page.locator('#customForm').isVisible())
  await page.fill('#url',base+'/broken')
  await page.fill('#customName','New FM')
  await page.click('#customForm .primary')
  await other.waitForFunction(() => state.station.name === 'New FM')
  await other.fill('#customName','Stale')
  await other.click('#customForm .primary')
  assert.ok(await other.locator('#customForm').isVisible())
  await other.click('#close')
  await other.click('[data-view=recent]')
  assert.deepEqual(await history(),[['New FM',1],['Next FM',0]])
  assert.deepEqual(await page.evaluate(() =>
    [state.status,state.line,read('last',null).name,read('favorites',[])[0].name]),['live',1,'New FM','New FM'])
  assert.equal(hits.length,requests)
  assert.ok(await page.evaluate(() => {
    const snapshot = () => ['custom','favorites','last','recent'].map(key => localStorage.getItem(key)).join('|')
    const before = snapshot()
    const set = Storage.prototype.setItem
    Storage.prototype.setItem = function(key,val) {
      if (key === 'custom') throw new DOMException('Quota','QuotaExceededError')
      return set.call(this,key,val)
    }
    try {
      editCustom(read('custom',[])[0],null)
      return snapshot() === before && state.status === 'live'
    } finally { Storage.prototype.setItem = set }
  }))
  await page.evaluate(base => insert([custom('Reimported',base+'/broken')]),base)
  await other.waitForFunction(() => state.station.name === 'Reimported')
  assert.equal(await page.evaluate(() => read('favorites',[])[0].name),'Reimported')
  assert.deepEqual((await history())[0],['Reimported',1])
  assert.deepEqual(await page.evaluate(()=>[state.status,state.line]),['live',1])
  assert.equal(hits.length,requests)
  console.log('Rename, stale edits, duplicate URLs, storage rollback and reimport OK')

  await openEditor(page)
  await page.fill('#url',base+'/moved')
  await page.click('#customForm .primary')
  await other.waitForFunction(base => state.station.sources[0][0] === base+'/moved' && state.status === 'idle',base)
  assert.equal(await page.evaluate(() => read('last',null).sources[0][0]),base+'/moved')
  assert.ok(!hits.includes('/moved'))
  // The muted browser can reclaim a silent document after 30 s, even with a
  // decoded WAV. Exercise a cold start from the idle, edited selection.
  await page.evaluate(async () => {
    if ((await chrome.runtime.getContexts({contextTypes:['OFFSCREEN_DOCUMENT']})).length)
      await chrome.offscreen.closeDocument()
  })
  await page.click('#play')
  await live('Reimported')
  await page.click('#settings')
  await page.click('#clearRecent')
  await page.click('#options .destructive')
  await other.waitForFunction(() => view === 'recent' && !results.length)
  assert.equal(await page.evaluate(async () =>
    (await chrome.runtime.sendMessage({to:'player',command:{type:'state'}}))?.status),'live')
  await page.reload()
  await live('Reimported')
  assert.deepEqual(await history(),[])
  assert.equal(await page.evaluate(() => read('last',null)),null)
  assert.equal(await page.evaluate(() => read('favorites',[])[0].name),'Reimported')
  await page.bringToFront()
  const played = hits.length
  await page.evaluate(() => chrome.offscreen.closeDocument())
  await page.waitForFunction(() => state.status === 'idle',null,{timeout:9000})
  assert.equal(await page.evaluate(() => state.station.name),'Reimported')
  assert.equal(hits.length,played)
  assert.deepEqual(await history(),[])
  await page.click('#play')
  await live('Reimported')
  console.log('Reclaimed live document returns to idle and waits for manual play')
  await page.click('[data-view=custom]')
  const remove = async () => {
    await page.locator('.row > button:last-child').first().click()
    await page.locator('#options button').last().click()
  }
  await remove()
  await page.locator('#options button').first().click()
  assert.equal(await page.evaluate(() => state.status),'live')
  await page.evaluate(() => play(state.station,0))
  await live('Reimported')
  assert.deepEqual(await history(),[['Reimported',0]])
  await remove()
  await page.click('#options .destructive')
  await other.waitForFunction(() => state.status === 'idle' && !!state.station.code && !results.length)
  assert.deepEqual(await page.evaluate(() => [read('last',null),read('favorites',[]),read('recent',[]),
    read('custom',[]).map(row=>row.name)]),[null,[],[],['Next FM']])
  await other.close()
  console.log('URL migration, history clearing while live, deletion and second-window sync OK')

  await page.evaluate(async () => {
    if ((await chrome.runtime.getContexts({contextTypes:['OFFSCREEN_DOCUMENT']})).length)
      await chrome.offscreen.closeDocument()
  })
  await page.evaluate(base => play(custom('Closed popup',base+'/delayed')),base)
  await page.waitForFunction(() => state.status === 'loading')
  await page.close()
  releaseAudio()
  const send = type => worker.evaluate(type => chrome.runtime.sendMessage({to:'player',command:{type}}),type)
  let status
  for (let n=0;n<60;n++) {
    status = (await send('state')).status
    if (status === 'live') break
    await new Promise(resolve => setTimeout(resolve,80))
  }
  assert.equal(status,'live')
  await send('stop')
  const reopened = await ctx.newPage()
  await reopened.goto(url)
  await reopened.locator('.station').first().waitFor()
  assert.deepEqual(await reopened.evaluate(() => [read('recent',[])[0]?.name,read('last',null)?.name]),
    ['Closed popup','Closed popup'])
  await reopened.evaluate(base => play(custom('Bad URL',base+'/broken')),base)
  await reopened.waitForFunction(() => state.status === 'failed')
  assert.equal(await reopened.evaluate(() => read('last',null).name),'Closed popup')
  console.log('Offscreen history after popup closure and failed station recovery OK')
} finally {
  await ctx.close()
  server.closeAllConnections()
  server.close()
}
