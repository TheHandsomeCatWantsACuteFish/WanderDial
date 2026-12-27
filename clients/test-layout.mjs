// Run after building the extension. All inputs are local and audio is simulated.
import {chromium} from 'playwright'
import {fileURLToPath} from 'node:url'
import {readFileSync} from 'node:fs'
import assert from 'node:assert/strict'

const version = JSON.parse(readFileSync(new URL('package.json', import.meta.url))).version
const ext = fileURLToPath(new URL('../out/WanderDial-Chrome-Edge-'+version, import.meta.url))
const ctx = await chromium.launchPersistentContext('', {
  channel:process.env.TEST_CHANNEL || 'chromium', offline:true, headless:true,
  args:['--mute-audio','--load-extension='+ext,'--disable-extensions-except='+ext]
})
try {
  const worker = ctx.serviceWorkers()[0] || await ctx.waitForEvent('serviceworker',{timeout:12000})
  const page = await ctx.newPage()
  await page.goto(new URL('index.html', worker.url()).href)
  await page.locator('.station').first().waitFor()
  await page.waitForFunction(() => !catalog.manifest.partial)
  for (const language of ['zh','en']) {
    await page.evaluate(language => {
      store(pref,language)
      changeLanguage()
      const station = compact(catalog.stations[1])
      station.name = 'WanderDial · Very long station title · 音乐之声'.repeat(3)
      reflect({station,line:0,status:'live',until:Date.now()+7200000})
      $('region').value = 'CN'
      $('area').value = '北京'
      filter()
    }, language)
    for (const [width,height] of [[320,480],[360,545],[420,574],[585,320],[740,450],[760,520],[960,528],[970,530]]) {
      await page.setViewportSize({width,height})
      const issues = await page.evaluate(() => {
        const issues = []
        for (const q of ['body','aside','.brand','nav','.controls','header','.filters','.tools']) {
          const el = document.querySelector(q)
          if (el.scrollWidth > el.clientWidth+1) issues.push(q)
        }
        for (const id of ['prev','play','next','shuffle','star','line','sleep','mute']) {
          const b = $(id).getBoundingClientRect(), deck = $('deck').getBoundingClientRect()
          if (!b.width || b.left < deck.left || b.right > deck.right) issues.push(id)
        }
        if ($('list').clientHeight < 96) issues.push('list')
        if ($('title').scrollWidth <= $('title').clientWidth) issues.push('title not clipped')
        return issues
      })
      assert.deepEqual(issues,[],language+' '+width+'x'+height+' '+issues.join(', '))
    }
  }
  console.log('16 layout checks passed with long names and active sleep timer')
  for (const language of ['zh','en']) {
    await page.evaluate(lang=>{store(pref,lang);changeLanguage()},language)
    for (const [width,height] of [[320,480],[420,574],[585,320]]) {
      await page.setViewportSize({width,height})
      await page.click('#sleep')
      assert.deepEqual(await page.evaluate(()=>[
        $('panel').scrollWidth <= $('panel').clientWidth+1,
        document.querySelector('.timer-form input').offsetWidth > 105,
        [...document.querySelectorAll('.timer-grid button')].every(b=>b.scrollWidth<=b.clientWidth+1)
      ]),[true,true,true])
      await page.click('#close')
    }
  }
  console.log('Sleep timer fits small and landscape windows in both languages')
  await page.setViewportSize({width:320,height:360})
  await page.click('#settings')
  await page.locator('#offline').scrollIntoViewIfNeeded()
  assert.ok(await page.locator('#close').evaluate(el => el.getBoundingClientRect().y >= 0))
  await page.click('#close')
  await page.click('#add')
  const file = page.locator('#file')
  const playlist = '#EXTM3U\n#EXTINF:-1,Wrong\nftp://invalid.test/bad\nhttps://example.org/one\n' +
    '#extinf:-1 group-title="Jazz, Blues",Radio, FM\rhttps://example.org/two\r'.repeat(1001)
  await file.setInputFiles({name:'radio.m3u',mimeType:'audio/x-mpegurl',buffer:Buffer.from(playlist)})
  await page.waitForFunction(() => view === 'custom',{},{timeout:4500})
  assert.deepEqual(await page.locator('.info b').allTextContents(),['example.org','Radio, FM'])
  assert.equal(await file.inputValue(),'')
  console.log('Scrollable dialog header, M3U deduplication and station labels OK')

  const retained = await page.evaluate(() => {
    const saved = Array.from({length:120},(_,i) => custom('Station '+i,'https://example.org/'+i))
    store('favorites',saved)
    favoriteIds = favoriteKeys()
    selectView('favorites')
    draw(75)
    const height = list.firstElementChild.getBoundingClientRect().height
    list.scrollTop = 60*height+10
    const top = list.scrollTop
    const heart = list.children[61].querySelector('.fav')
    const pressed = heart.getAttribute('aria-pressed')
    heart.click()
    return [top > 0, list.scrollTop === top, pressed, results.length, results[60].name, results[61].name]
  })
  assert.deepEqual(retained,[true,true,'true',119,'Station 60','Station 62'])
  console.log('Removing a favorite below the first page preserves the scroll position')

  // Simulate a delayed player response. Consecutive skips must advance from
  // the most recent request even when the first response hasn't arrived yet.
  const listening = await page.evaluate(async () => {
    const stations = ['A','B','C','D'].map(name => custom(name,'https://example.org/'+name))
    stations[0].sources.push(['https://example.org/backup','MP3',64])
    store('custom',stations)
    store('recent',[])
    selectView('custom')
    const played = []
    dispatch = async (type,c) => {
      if (type === 'stop') return reflect({...state,status:'idle'})
      if (type !== 'play') return
      played.push([c.station.name,c.line])
      await Promise.resolve()
      rememberListen(c.station,c.line,currentEntry)
      reflect({station:c.station,line:c.line,status:'live'})
    }
    await play(stations[0],1)
    await play(stations[0])
    step(1)
    step(1)
    step(1)
    await new Promise(resolve => setTimeout(resolve,0))
    await play(stations[0])
    const switched = $('streamPosition').textContent
    const previous = read('recent',[])[0]
    const removed = {...previous,sources:[previous.sources[0],['https://example.org/new','MP3',128]]}
    const reset = preferredStream(removed)
    const reordered = {...previous,sources:[previous.sources[0],removed.sources[1],previous.sources[1]]}
    return {played,switched,reset,reordered:preferredStream(reordered)}
  })
  assert.deepEqual(listening,{played:[['A',1],['B',0],['C',0],['D',0],['A',1]],switched:'2/2',reset:0,reordered:2})
  const current = () => page.locator('#title').innerText()
  await page.evaluate(() => document.activeElement.blur())
  await page.keyboard.press('ArrowRight')
  assert.equal(await current(),'B')
  await page.keyboard.press('ArrowLeft')
  assert.equal(await current(),'A')
  await page.keyboard.press('Space')
  assert.equal(await page.evaluate(() => state.status),'idle')
  await page.keyboard.press('Space')
  assert.equal(await page.evaluate(() => state.line),1)
  await page.keyboard.press('m')
  assert.equal(await page.locator('#volume').inputValue(),'0')
  await page.keyboard.press('Control+k')
  await page.keyboard.type('m ')
  await page.keyboard.press('ArrowRight')
  assert.equal(await page.locator('#search').inputValue(),'m ')
  assert.equal(await page.locator('#volume').inputValue(),'0')
  assert.equal(await current(),'A')
  await page.click('#settings')
  await page.keyboard.press('ArrowRight')
  await page.keyboard.press('m')
  assert.equal(await page.locator('#volume').inputValue(),'0')
  assert.equal(await current(),'A')
  console.log('Remembered stream, rapid skips, repeated clicks and shortcut focus OK')
} finally { await ctx.close() }
