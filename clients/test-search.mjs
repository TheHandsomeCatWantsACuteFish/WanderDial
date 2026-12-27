// Test the packaged search index and control flow offline, without opening a stream.
import {chromium} from 'playwright'
import {fileURLToPath} from 'node:url'
import {readFileSync} from 'node:fs'
import assert from 'node:assert/strict'

const version = JSON.parse(readFileSync(new URL('package.json',import.meta.url))).version
const ext = fileURLToPath(new URL('../out/WanderDial-Chrome-Edge-'+version,import.meta.url))
const ctx = await chromium.launchPersistentContext('',{
  channel:process.env.TEST_CHANNEL || 'chromium',headless:true,offline:true,
  args:['--mute-audio','--load-extension='+ext,'--disable-extensions-except='+ext]
})
try {
  const worker = ctx.serviceWorkers()[0] || await ctx.waitForEvent('serviceworker',{timeout:12000})
  const page = await ctx.newPage()
  const errors = []
  page.on('pageerror',error=>errors.push(error.message))
  await page.goto(new URL('index.html',worker.url()).href)
  await page.waitForFunction(()=>!catalog?.manifest.partial)
  const query = async text => {
    await page.fill('#search',text)
    await page.press('#search','Enter')
    return page.evaluate(()=>results[0]?.name)
  }
  for (const q of ['CNR3','cnr 3','ＣＮＲ－３','CNR–3']) assert.equal(await query(q),'CNR-3 音乐之声')
  assert.equal(await query('bbcworldservice'),'BBC World Service')
  for (const q of ['FM1039','ＦＭ１０３．９','103.9 FM','103.9MHz'])
    assert.equal(await query(q),'北京交通广播')
  await page.locator('.fav').first().click()
  await page.evaluate(()=>rememberListen(compact(results[0]),0))
  for (const tab of ['favorites','recent']) {
    await page.click('[data-view='+tab+']')
    assert.equal(await query('FM1039'),'北京交通广播')
    assert.equal(await query('Beijing Traffic'),'北京交通广播')
  }
  await page.click('[data-view=discover]')
  assert.equal(await page.inputValue('#search'),'103.9MHz')
  assert.equal(await query(''),'CNR-3 音乐之声')
  console.log('Full-width input, joined names, dial frequencies and saved station aliases passed')

  await page.selectOption('#region','CN')
  await page.selectOption('#area','北京')
  await page.selectOption('#region','GB')
  await page.selectOption('#region','CN')
  assert.equal(await page.inputValue('#area'),'')
  await page.click('[data-genre=音乐]')
  const before = await page.evaluate(()=>{
    draw(90)
    const height = list.firstElementChild.getBoundingClientRect().height
    list.scrollTop = 60*height + 9
    return [stationId(results[60]),list.scrollTop]
  })
  assert.ok(before[1]>3000)
  await page.click('[data-view=favorites]')
  assert.equal(await page.inputValue('#search'),'Beijing Traffic')
  await page.click('[data-view=discover]')
  assert.deepEqual(await page.evaluate(()=>[stationId(results[60]),list.scrollTop]),before)
  assert.equal(await page.inputValue('#region'),'CN')
  assert.equal(await page.locator('#genres .selected').getAttribute('data-genre'),'音乐')
  assert.equal(await query('BBC World Service'),undefined)
  await page.locator('.reset-results').click()
  assert.equal(await page.inputValue('#search'),'BBC World Service')
  assert.equal(await page.inputValue('#region'),'')
  assert.equal(await page.locator('.info b').first().textContent(),'BBC World Service')
  await query('nothing-719824')
  await page.locator('.reset-results').click()
  assert.equal(await page.inputValue('#search'),'')
  assert.ok(await page.evaluate(()=>results.length>50000))
  console.log('Per-tab scroll position, query and genre, province reset and empty results actions passed')

  const played = await page.evaluate(async()=>{
    const hits = []
    const rows = ['Old station','Radio-Alpha','Radio Bravo'].map((name,i)=>custom(name,'https://example.org/'+i))
    insert(rows)
    dispatch = async (type,c) => { if (type==='play') hits.push(c.station.name) }
    for (const [query,action] of [['radioalpha','next'],['radiobravo','shuffle'],['missing','prev']]) {
      $('search').value = query
      $('search').dispatchEvent(new Event('input'))
      $(action).click()
      await Promise.resolve()
    }
    return hits
  })
  assert.deepEqual(played,['Radio-Alpha','Radio Bravo'])
  assert.deepEqual(errors,[])
  console.log('Immediate skip and shuffle use the new query without starting an old station')
} finally { await ctx.close() }
