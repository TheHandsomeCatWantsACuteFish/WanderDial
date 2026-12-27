// Backup v1. Catalog favorites reference the receiving catalog by code and name.
// Custom favorites reference the custom array by index, independent of URL normalization.
const backupLimit = 4 * 1024 * 1024
const backupItemLimit = 5000

function backupCheck(ok) {
  if (!ok) throw Error('Invalid WanderDial backup')
}
function backupText(text,max) {
  backupCheck(typeof text === 'string' && text.trim() && text.length <= max && !/[\u0000-\u001f]/.test(text))
  return text.trim()
}
function backupUrl(url) {
  const address = backupText(url,4096)
  const parsed = new URL(address)
  backupCheck(/^https?:\/\//i.test(address) && !parsed.username && !parsed.password &&
    !/[\s\\]/.test(address) && parsed.href.length <= 4096)
  return parsed.href
}
function makeBackup(customRows,favorites) {
  const custom = [], indices = new Map()
  function include(s) {
    const key = stationId(s)
    if (!indices.has(key)) {
      indices.set(key,custom.length)
      custom.push({name:backupText(s.name,100),urls:s.sources.map(route=>backupUrl(route[0]))})
    }
    return indices.get(key)
  }
  for (const s of customRows) include(s)
  const refs = favorites.map(s => s.code ? {code:s.code,name:backupText(s.name,1024)} : {custom:include(s)})
  backupCheck(custom.length <= backupItemLimit && refs.length <= backupItemLimit)
  const blob = new Blob([JSON.stringify({format:'WanderDial',version:1,custom,favorites:refs})],
    {type:'application/json'})
  backupCheck(blob.size <= backupLimit)
  return {blob,stations:custom.length,stars:refs.length}
}

function parseBackup(text,httpsOnly) {
  const data = JSON.parse(text.replace(/^\uFEFF/,''))
  backupCheck(data?.format === 'WanderDial' && data.version === 1 &&
    [data.custom,data.favorites].every(rows=>Array.isArray(rows) && rows.length <= backupItemLimit))
  const stations = data.custom.map(entry => {
    const name = backupText(entry?.name,100)
    backupCheck(Array.isArray(entry.urls) && entry.urls.length > 0 && entry.urls.length <= 128)
    const urls = entry.urls.map(backupUrl).filter(url=>!httpsOnly || url.startsWith('https:'))
    if (!urls.length) return null
    return {name,code:'',area:'',genre:'',sources:urls.map(url=>
      [url,/\.m3u8$/i.test(new URL(url).pathname) ? 'HLS' : '音频',0])}
  })
  const refs = data.favorites.map(ref => {
    backupCheck(ref && typeof ref === 'object')
    if (Object.hasOwn(ref,'custom')) {
      backupCheck(Number.isSafeInteger(ref.custom) && ref.custom >= 0 && ref.custom < stations.length)
      return ref.custom
    }
    backupCheck(typeof ref.code === 'string' && /^[A-Z]{2}$/.test(ref.code))
    return ref.code + ':' + backupText(ref.name,1024)
  })
  return {stations,refs}
}

// Build a preview without touching storage. Never replace the listener's local
// name or streams, even when the imported custom station is also a favorite.
function planRestore(backup,lookup,local,stars) {
  const custom = [...local], favorites = [...stars]
  const known = new Map(local.map(s=>[stationId(s),s]))
  const saved = new Set(stars.map(s=>stationId(lookup.get(stationId(s)) || s)))
  let duplicate = 0, missing = 0
  const mapped = backup.stations.map(s => {
    if (!s) { missing++; return null }
    const id = stationId(s)
    if (known.has(id)) { duplicate++; return known.get(id) }
    known.set(id,s)
    custom.push(s)
    return s
  })
  for (const ref of backup.refs) {
    const s = typeof ref === 'number' ? mapped[ref] : lookup.get(ref)
    if (!s) { missing++; continue }
    const id = stationId(s)
    if (saved.has(id)) { duplicate++; continue }
    saved.add(id)
    favorites.push(compact(s))
  }
  return {custom,favorites,duplicate,missing,stations:custom.length-local.length,stars:favorites.length-stars.length}
}
