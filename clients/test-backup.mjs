// Exercise the release UI with no internet access. Android reads this same fixture.
import {chromium} from 'playwright'
import {fileURLToPath} from 'node:url'
import {readFileSync} from 'node:fs'
import assert from 'node:assert/strict'

const fixture = readFileSync(new URL('../app/src/test/resources/backup-v1.json',import.meta.url))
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
  await page.evaluate(()=>{
    store(pref,'zh')
    changeLanguage()
    const kept = custom('Existing name','https://example.org/fm')
    const history = custom('Private','https://example.org/private')
    store('custom',[kept])
    store('recent',[history])
    store('last',history)
  })
  const read = () => page.evaluate(()=>['favorites','custom','recent','last'].map(k=>localStorage.getItem(k)))
  const load = async buffer => {
    await page.setInputFiles('#libraryFile',{name:'stations.json',mimeType:'application/json',buffer})
    await page.locator('.backup-counts').waitFor()
    return page.locator('.backup-counts dd').allTextContents()
  }
  const before = await read()
  await page.click('#settings')
  assert.deepEqual(await load(fixture),['3','1','1','1'])
  assert.deepEqual(await read(),before)
  await page.locator('#options button').last().click()
  assert.deepEqual(await read(),before)
  await page.click('#settings')
  await load(fixture)
  await page.click('#options .primary')
  const saved = await read()
  assert.deepEqual(saved.slice(2),before.slice(2))
  assert.deepEqual(JSON.parse(saved[0]).map(s=>s.name),['北京交通广播','Existing name','Local FM'])
  assert.deepEqual(JSON.parse(saved[1]).map(s=>s.name),['Existing name','Local FM'])
  await page.click('#settings')
  assert.deepEqual(await load(fixture),['0','0','5','1'])
  assert.equal(await page.locator('#options .primary').count(),0)
  await page.click('#close')
  assert.deepEqual(await read(),saved)
  console.log('Portable fixture preview, cancel, local names, missing stations and duplicate restore passed')

  await page.click('#settings')
  await page.selectOption('#language','en')
  await page.click('#exportLibrary')
  assert.deepEqual(await page.locator('.backup-counts dd').allTextContents(),['3','2'])
  const start = page.waitForEvent('download')
  await page.click('#options .primary')
  const download = await start
  assert.equal(download.suggestedFilename(),'WanderDial-backup.json')
  const file = readFileSync(await download.path())
  const doc = JSON.parse(file)
  assert.deepEqual(doc.favorites,[{code:'CN',name:'北京交通广播'},{custom:0},{custom:1}])
  assert.equal(doc.version,1)
  assert.ok(!file.includes('private') && !file.includes('sources'))
  await page.evaluate(()=>{ for(const k of ['favorites','custom']) localStorage.removeItem(k) })
  await page.click('#settings')
  assert.deepEqual(await load(file),['3','2','0','0'])
  // Another window adds a station while the preview is open.
  await page.evaluate(()=>store('custom',[custom('Other window','https://example.org/fm')]))
  await page.click('#options .primary')
  assert.deepEqual(await page.locator('.backup-counts dd').allTextContents(),['3','1','1','0'])
  await page.click('#options .primary')
  await page.reload()
  await page.waitForFunction(()=>!catalog?.manifest.partial)
  await page.click('[data-view=favorites]')
  assert.deepEqual(await page.locator('.info b').allTextContents(),['北京交通广播','Other window','Local FM'])
  console.log('Private export, browser download, reload and concurrent restore passed')

  const valid = await read()
  await page.click('#settings')
  for (const buffer of [Buffer.alloc(4194305),Buffer.from('{'),Buffer.from([0xff]),
      Buffer.from(JSON.stringify({...doc,version:2})),Buffer.from(JSON.stringify({...doc,favorites:[{custom:99}]})),
      Buffer.from(JSON.stringify({...doc,custom:[{name:'Test',urls:['file:///abc']}]})),
      Buffer.from(JSON.stringify({...doc,custom:[{name:'Test',urls:['https://user:password@example.org/']}]}))]) {
    await page.evaluate(()=>$('toast').hidden=true)
    await page.setInputFiles('#libraryFile',{name:'bad.json',mimeType:'application/json',buffer})
    await page.locator('#toast').waitFor()
    assert.match(await page.locator('#toast').textContent(),/valid WanderDial backup/)
    assert.deepEqual(await read(),valid)
  }
  assert.deepEqual(errors,[])
  console.log('Oversized, damaged, unknown version, bad index, unsupported and credential URLs rejected')
} finally { await ctx.close() }
