// Run after node clients/build.mjs. No public station or update server is contacted.
import {chromium} from 'playwright'
import {readFileSync} from 'node:fs'
import {fileURLToPath,pathToFileURL} from 'node:url'
import {resolve} from 'node:path'
import assert from 'node:assert/strict'

const {version} = JSON.parse(readFileSync(new URL('package.json',import.meta.url)))
const root = process.argv[2] ? pathToFileURL(resolve(process.argv[2])+'/') :
  new URL('../out/WanderDial-Windows-x64-'+version+'/ui/',import.meta.url)
const browser = await chromium.launch({channel:process.env.TEST_CHANNEL || undefined})
try {
  const page = await browser.newPage({viewport:{width:1080,height:738}})
  const errors = []
  page.on('pageerror',e => errors.push(e.message))
  const firstRead = Promise.withResolvers()
  let loads = 0
  await page.route('**/*',async route => {
    const url = new URL(route.request().url())
    if (url.host !== 'desktop.test' || !/^\/[\w.-]+$/.test(url.pathname)) return route.abort()
    if (url.pathname === '/stations.pack') {
      loads++
      if (loads === 1) {
        await firstRead.promise
        return route.fulfill({body:'corrupted'})
      }
    }
    return route.fulfill({path:fileURLToPath(new URL(url.pathname.slice(1),root))})
  })
  await page.addInitScript(() => {
    window.chrome ??= {}
    window.chrome.webview = {}
    window.mediaKeys = {}
    Object.defineProperty(navigator,'mediaSession',{value:{
      setActionHandler(key,handler) { window.mediaKeys[key] = handler }
    }})
    window.online = false
    Object.defineProperty(navigator,'onLine',{get:()=>window.online})
    window.Audio = class {
      currentTime = 0
      async play() { this.onplaying() }
      pause() {}
      load() {}
      removeAttribute() {}
    }
  })
  await page.goto('http://desktop.test/index.html',{waitUntil:'domcontentloaded'})
  await page.waitForFunction(() => document.querySelector('#list .station'))
  const selected = await page.evaluate(async () => {
    const station = catalog.stations.find(s => s.sources[0][1] !== 'HLS')
    await play(station)
    return [catalog.stations.length, state.status,state.station.name,$('update').disabled]
  })
  assert.equal(selected[0],100)
  assert.equal(selected[1],'live')
  assert.equal(selected[3],true)
  await page.locator('#list .fav').first().click()
  await page.fill('#search','Jazz')
  await page.waitForFunction(() => results.every(s => s.keywords.includes('jazz')))
  firstRead.resolve()
  await page.waitForSelector('.retry-catalog')
  assert.equal(await page.evaluate(() => state.status),'live')
  assert.ok(await page.isEnabled('#offline'))
  await page.click('.retry-catalog')
  await page.waitForFunction(() => !catalog.manifest.partial)
  assert.equal(loads,2)
  assert.deepEqual(await page.evaluate(() => [
    catalog.stations.length === packagedBundle.original.stations && catalog.stations.length > 50000,
    results.length > 0, $('search').value, state.status, state.station.name,
    read('favorites',[]).length, read('attempt',0)
  ]),[true,true,'Jazz','live',selected[2],1,0])
  assert.ok(await page.evaluate(() => packagedBundle.starter.every((row,index) =>
    JSON.stringify(row[5]) === catalog.stations[index].sources && row[0] === catalog.stations[index].name)))
  console.log('Desktop preview, playback, retry after corrupt data, search and favorites passed')
  const positions = await page.evaluate(async () => {
    await dispatch('stop')
    $('search').value = ''
    filter()
    draw()
    list.scrollTop = 3700
    const before = list.scrollTop
    $('language').value = 'zh'
    $('language').dispatchEvent(new Event('change'))
    const translated = list.scrollTop
    const height = list.firstElementChild.getBoundingClientRect().height
    const anchor = results[Math.floor(before/height)].name
    const stations = catalog.stations.slice(2)
    install({...catalog,stations})
    return [before,translated,results[Math.floor(list.scrollTop/height)].name === anchor]
  })
  assert.ok(positions[0]>3000)
  assert.equal(positions[0],positions[1])
  assert.ok(positions[2])
  assert.deepEqual(await page.evaluate(async () => {
    let checks = 0
    updateCatalog = async (_manifest,_mode,report) => { report('github'); checks++ }
    window.online = true
    window.dispatchEvent(new Event('online'))
    await new Promise(resolve => setTimeout(resolve,0))
    window.dispatchEvent(new Event('online'))
    return [checks,read('lastRoute',''),read('attempt',0)>0]
  }),[1,'github',true])
  assert.deepEqual(await page.evaluate(async () => {
    let checks = 0
    updateCatalog = async (_manifest,_mode,report) => {
      report('github')
      if (++checks === 1) throw Error('Simulated network timeout')
    }
    await check(true)
    store('attempt',Date.now()-14*60000)
    await check(false)
    const throttled = checks
    store('attempt',Date.now()-15*60000)
    await check(false)
    store('attempt',Date.now()-16*60000)
    await check(false)
    return [throttled, checks, read('updateFailed',true)]
  }),[1,2,false])
  assert.deepEqual(errors,[])
  console.log('Desktop scroll anchoring, language switch and offline-to-online update passed')
  assert.deepEqual(await page.evaluate(async () => {
    insert(['Talk 1','Jazz','Talk 2'].map((name,i)=>custom(name,'https://example.org/'+i)))
    await play(results[0])
    await dispatch('sleep',{minutes:7})
    const deadline = state.until
    $('search').value = 'Talk'
    $('search').dispatchEvent(new Event('input'))
    await mediaKeys.nexttrack()
    const next = state.station.name
    mediaKeys.pause()
    await mediaKeys.nexttrack()
    const paused = [state.status,state.station.name]
    await $('play').onclick()
    const resumed = [state.status,state.station.name,state.until === deadline && deadline > Date.now()]
    await mediaKeys.previoustrack()
    const previous = state.station.name
    mediaKeys.stop()
    mediaKeys.play()
    return [next,paused,resumed,previous,state.status,state.until]
  }),['Talk 2',['paused','Talk 2'],['live','Talk 2',true],'Talk 1','idle',0])
  assert.deepEqual(errors,[])
  console.log('Desktop media keys apply the latest search and resume from the UI without resetting sleep')
} finally { await browser.close() }
