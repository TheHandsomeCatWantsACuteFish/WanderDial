const repository = 'TheHandsomeCatWantsACuteFish/WanderDial'
const channels = {
  // Release redirects don't support browser CORS. Use the same verified data branch as the mirror.
  github: webPlayer ? 'https://raw.githubusercontent.com/'+repository+'/airdial-data/' :
    'https://github.com/'+repository+'/releases/download/catalog-v1/',
  cdn: 'https://cdn.jsdelivr.net/gh/'+repository+'@airdial-data/'
}
const bundled = '99aabaf8a32c0660193580c35f89f8dd330a263cec5ad24a3a1bfc9f44e6c830'
const desktop = !webPlayer && (!!window.chrome?.webview || location.protocol === 'wanderdial:')
const relayUrl = url => (location.protocol === 'wanderdial:' ? 'wanderdial://app/relay?url=' :
  'http://bridge.airdial.example/relay?url=') + encodeURIComponent(url)
const regionNames = Object.fromEntries(['en','zh-CN'].map(lang => [lang, new Intl.DisplayNames(lang,{type:'region'})]))
// Region codes and CN subdivisions share labels but keep their original filter keys.
const fixedRegions = new Map([
  ['HK', {area:'香港', 'zh-CN':'中国香港', en:'Hong Kong, China'}],
  ['MO', {area:'澳门', 'zh-CN':'中国澳门', en:'Macao, China', alias:'Macau'}],
  ['TW', {area:'台湾', 'zh-CN':'中国台湾', en:'Taiwan, China'}]
])
const fixedAreas = new Map()
for (const entry of fixedRegions.values()) {
  fixedAreas.set(entry.area,entry)
  fixedAreas.set(entry['zh-CN'],entry)
}
const fixedRegion = s => s.code === 'CN' ? fixedAreas.get(s.area) : fixedRegions.get(s.code)
const country = code => fixedRegions.get(code)?.[locale] ??
  (code === 'ZZ' ? tr('其他地区') : code ? regionNames[locale].of(code) : tr('自建'))
const areaName = area => fixedAreas.get(area)?.[locale] ?? tr(area)
const searchRegions = new Map()
function searchLabels(s) {
  const fixed = fixedRegion(s)
  if (s.code && !searchRegions.has(s.code)) {
    searchRegions.set(s.code,[s.code,regionNames.en.of(s.code),regionNames['zh-CN'].of(s.code)].join(' '))
  }
  return [s.name, s.genre, s.area, english[s.genre], english[s.area],
    ...(fixed ? [fixed.en, fixed['zh-CN'], fixed.alias] : []),
    searchRegions.get(s.code)].join(' ').toLowerCase()
}
function canParseUrl(url) {
  if (URL.canParse) return URL.canParse(url)
  try { new URL(url); return true } catch { return false }
}
function validRoutes(sources, maxLength = 4096) {
  return Array.isArray(sources) && sources.length > 0 && sources.length <= 128 &&
    sources.every(route => Array.isArray(route) && typeof route[0] === 'string' &&
      route[0].length <= maxLength && /^https?:\/\//i.test(route[0]) && canParseUrl(route[0]) &&
      typeof route[1] === 'string' && route[1].length && Number.isSafeInteger(route[2]) && route[2] >= 0)
}
function validStation(s) {
  return typeof s?.name === 'string' && s.name.trim() && typeof s.code === 'string' &&
    /^(?:[A-Z]{2})?$/.test(s.code) && typeof s.area === 'string' && typeof s.genre === 'string' &&
    validRoutes(s.sources)
}
function read(key, fallback) {
  let value
  try { value = JSON.parse(localStorage.getItem(storagePrefix + key)) } catch { return fallback }
  if (key === 'last') return validStation(value) ? value : fallback
  if (Array.isArray(fallback)) return Array.isArray(value) ? value.filter(validStation) : fallback
  if (key === 'volume' || key === 'priorVolume')
    return Number.isFinite(value) && value >= 0 && value <= 1 ? value : fallback
  return typeof value === typeof fallback ? value : fallback
}
function label(s) {
  const fixed = fixedRegion(s)
  const place = fixed ? [fixed[locale]] : [country(s.code), s.code === 'CN' ? areaName(s.area) : '']
  return [...place, tr(s.genre)].filter(Boolean).join(' · ')
}
const stationId = s => s.code ? s.code + ':' + s.name : s.sources[0][0]
function compact({name, code, area, genre, sources}) {
  return {name, code, area, genre, sources: typeof sources === 'string' ? JSON.parse(sources) : sources}
}
function emptyCatalog(original,partial) {
  return {stations:[],names:new Map(),lookup:new Map(),
    manifest:{...builtIn,...original,schema:3,partial}}
}
function addCatalogRow(data,[name,code,area,genre,keywords,sources]) {
  const item = {name,code,area,genre,sources,keywords}
  item.keywords = searchLabels(item) + ' ' + keywords
  data.stations.push(item)
  data.lookup.set(stationId(item),item)
  if (!data.names.has(code)) data.names.set(code,country(code))
}
let sql = webPlayer ? null : initSqlJs()
const database = new Promise((resolve, reject) => {
  const op = indexedDB.open(webPlayer ? 'wanderdial-web' : 'airdial', 1)
  op.onupgradeneeded = () => op.result.createObjectStore('catalog')
  op.onerror = () => reject(op.error)
  op.onsuccess = () => resolve(op.result)
})

async function cache(value, key = 'latest') {
  const db = await database
  return new Promise((resolve, reject) => {
    const tx = db.transaction('catalog', value ? 'readwrite' : 'readonly')
    const data = tx.objectStore('catalog')
    const writingBundle = value && key === 'web'
    const op = writingBundle ? data.put(value,key) : data.get(key)
    if (value && !writingBundle) op.onsuccess = () => {
      // A slower tab must never overwrite a newer download committed by another tab.
      const other = op.result?.manifest
      if (other && (other.revision > value.manifest.revision ||
          (other.revision === value.manifest.revision && other.sha256 !== value.manifest.sha256)) &&
          validManifest(other) && op.result.bytes instanceof Uint8Array && sha256(op.result.bytes) === other.sha256) {
        tx.abort()
        return
      }
      data.put(value, 'latest')
    }
    tx.oncomplete = () => resolve(op.result)
    tx.onabort = () => reject(tx.error || Error(tr('目录校验失败')))
  })
}

async function limited(stream, limit) {
  const reader = stream.getReader()
  let size = 0
  const parts = []
  while (true) {
    const {done, value} = await reader.read()
    if (done) {
      if (parts.length === 1) return parts[0]
      const bytes = new Uint8Array(size)
      let offset = 0
      for (const part of parts) { bytes.set(part,offset); offset += part.length }
      return bytes
    }
    if ((size += value.length) > limit) { await reader.cancel(); throw Error(tr('文件过大')) }
    parts.push(value)
  }
}
const maxPack = 24 * 1024 * 1024
const builtIn = {sha256:bundled, revision:1797408251}
function validManifest(m) {
  return m?.schema === 3 && typeof m.sha256 === 'string' && /^[a-f0-9]{64}$/.test(m.sha256) &&
    Number.isSafeInteger(m.revision) && m.revision > 0 &&
    Number.isSafeInteger(m.bytes) && m.bytes > 0 && m.bytes <= maxPack &&
    Number.isSafeInteger(m.stations) && m.stations >= 30000 && m.stations <= 150000 &&
    Number.isSafeInteger(m.streams) && m.streams >= m.stations && m.streams <= 300000
}
function yieldToControls() {
  return globalThis.scheduler?.yield ? scheduler.yield() : new Promise(resolve => setTimeout(resolve,0))
}
async function catalogDigest(bytes) {
  if (globalThis.crypto?.subtle) {
    const digest = await crypto.subtle.digest('SHA-256',bytes)
    return Array.from(new Uint8Array(digest),n => n.toString(16).padStart(2,'0')).join('')
  }
  // Desktop app schemes may not expose Web Crypto. Keep the JS fallback responsive too.
  const hash = sha256.create()
  const block = 512 * 1024
  for (let i = 0; i < bytes.length; i += block) {
    if (i) await yieldToControls()
    hash.update(bytes.subarray(i,i+block))
  }
  return hash.hex()
}
async function unpack(bytes, manifest) {
  if (manifest !== builtIn && (!validManifest(manifest) || manifest.bytes !== bytes.length))
    throw Error(tr('清单格式不正确'))
  if (await catalogDigest(bytes) !== manifest.sha256)
    throw Error(tr('目录校验失败'))
  if (webPlayer && !sql) {
    await webScript('sql-wasm.js')
    sql ??= initSqlJs().catch(error => { sql = null; throw error })
  }
  const decompressed = new Blob([bytes]).stream().pipeThrough(new DecompressionStream('gzip'))
  const db = new (await sql).Database(await limited(decompressed, 128 * 1024 * 1024))
  const data = {stations:[],lookup:new Map(),names:new Map()}
  const {stations, lookup, names} = data
  let streams = 0, domestic = 0, total = 0
  try {
    if (db.exec('PRAGMA user_version')[0].values[0][0] !== 3) throw Error(tr('不支持此目录版本'))
    if (manifest !== builtIn && db.exec('PRAGMA quick_check')[0].values[0][0] !== 'ok')
      throw Error(tr('目录校验失败'))
    const stmt = db.prepare('SELECT name, code, area, genre, keywords, sources FROM stations ORDER BY rowid')
    let slice = performance.now()
    while (stmt.step()) {
      // Don't hold up audio controls and search while a large catalog is being decoded.
      if (!webPlayer && total % 256 === 0 && performance.now() - slice >= 10) {
        await yieldToControls()
        slice = performance.now()
      }
      const row = stmt.get()
      const [name, code, area, genre, keywords, sources] = row
      const routes = JSON.parse(sources)
      if (!name || typeof name !== 'string' || typeof code !== 'string' || !/^[A-Z]{2}$/.test(code) ||
          typeof area !== 'string' || typeof genre !== 'string' || typeof keywords !== 'string' ||
          !validRoutes(routes,2048) || total >= 150000)
        throw Error(tr('目录校验失败'))
      total++
      streams += routes.length
      if (streams > 300000) throw Error(tr('目录校验失败'))
      if (code === 'CN') domestic++
      // Keep full manifest counts for validation, but only offer HTTPS routes on the web.
      if (webPlayer) {
        const secure = routes.filter(([url]) => /^https:\/\//i.test(url))
        if (!secure.length) continue
        // Preserve the catalog's tested route order, including preferred HLS streams.
        if (secure.length !== routes.length) row[5] = JSON.stringify(secure)
      }
      addCatalogRow(data,row)
    }
    stmt.free()
    if (domestic < 500 || total < 30000 || !stations.length || (manifest !== builtIn &&
        (total !== manifest.stations || streams !== manifest.streams)))
      throw Error(tr('电台数量不符'))
    for (const [a,b,c,d] of db.exec("SELECT 'CN',old_name,'CN',current_name FROM cn_renames UNION ALL SELECT old_code,old_name,current_code,current_name FROM world_renames")[0]?.values || []) {
      const dest = lookup.get(c + ':' + d)
      if (dest && !lookup.has(a + ':' + b)) lookup.set(a + ':' + b, dest)
    }
  } finally { db.close() }
  if (webPlayer) {
    // Start with a station offering direct MP3 playback as well as fallback routes.
    const first = stations.findIndex(s => s.sources.includes('"MP3"') && JSON.parse(s.sources).length > 1)
    if (first > 0) stations.unshift(stations.splice(first,1)[0])
  }
  return {stations, lookup, names, manifest:{...manifest, schema:3, stations:total, streams, bytes:bytes.length}}
}
async function loadCatalog() {
  try {
    const saved = await cache()
    if (saved?.manifest?.revision >= builtIn.revision) return await unpack(saved.bytes, saved.manifest)
  } catch (err) { console.warn(err) }
  if (webPlayer) return loadWebBundle()
  return unpack(new Uint8Array(await (await fetch('stations.pack')).arrayBuffer()),
    builtIn)
}
async function download(name, max, channel = 'github') {
  const url = channels[channel] + name
  const response = await fetch(desktop ? relayUrl(url) : url,
    {cache: 'no-store', credentials: 'omit', signal: AbortSignal.timeout(name === 'manifest.json' ? 8000 : 60000)})
  if (!response.ok) throw Error(tr('下载失败'))
  return limited(response.body, max)
}
function validateUpdate(manifest, current) {
  if (!validManifest(manifest)) throw Error(tr('清单格式不正确'))
  const sameFile = manifest.sha256 === current.sha256
  if (manifest.revision < current.revision || (manifest.revision === current.revision && !sameFile))
    throw Error(tr('目录校验失败'))
  if (sameFile) {
    if (manifest.stations !== current.stations || manifest.streams !== current.streams || manifest.bytes !== current.bytes)
      throw Error(tr('目录校验失败'))
  }
}
async function applyUpdate(current, manifest, getBytes, imported) {
  validateUpdate(manifest, current)
  if (!current.partial && manifest.sha256 === current.sha256) {
    if (manifest.revision > current.revision) {
      const bytes = imported ?? (current.sha256 === bundled
        ? new Uint8Array(await (await fetch('stations.pack')).arrayBuffer()) : (await cache())?.bytes)
      if (!bytes || await catalogDigest(bytes) !== manifest.sha256) throw Error(tr('目录校验失败'))
      await cache({bytes, manifest})
      current.revision = manifest.revision
    }
    return
  }
  const bytes = await getBytes()
  const result = await unpack(bytes, manifest)
  await cache({bytes, manifest})
  return result
}

async function updateCatalog(current, mode = 'github', report = () => {}) {
  const routes = mode === 'auto' ? ['github','cdn'] : [mode]
  let lastError, manifest
  for (const channel of routes) {
    report(channel)
    try {
      // Once the manifest has been verified, the other route must supply exactly the same pack.
      if (!manifest) {
        const raw = await download('manifest.json', 16384, channel)
        const candidate = JSON.parse(new TextDecoder().decode(raw))
        validateUpdate(candidate,current)
        manifest = candidate
      }
      return await applyUpdate(current, manifest,
        () => download('stations-' + manifest.sha256 + '.pack', manifest.bytes, channel))
    } catch (err) { lastError = err }
  }
  throw lastError
}

// One bounded UTF-8 manifest line followed by the original gzip pack. Never follow links from a file.
async function importCatalog(file, current) {
  if (file.size > maxPack + 16385) throw Error(tr('文件过大'))
  const header = new Uint8Array(await file.slice(0,16385).arrayBuffer())
  const end = header.indexOf(10)
  if (end < 1) throw Error(tr('清单格式不正确'))
  const manifest = JSON.parse(new TextDecoder().decode(header.subarray(0,end)))
  validateUpdate(manifest,current)
  if (manifest.revision > Math.floor(Date.now()/1000)+86400 ||
      file.size !== end+1+manifest.bytes) throw Error(tr('目录校验失败'))
  const bytes = new Uint8Array(await file.slice(end+1).arrayBuffer())
  if (await catalogDigest(bytes) !== manifest.sha256) throw Error(tr('目录校验失败'))
  return applyUpdate(current,manifest,() => bytes,bytes)
}
