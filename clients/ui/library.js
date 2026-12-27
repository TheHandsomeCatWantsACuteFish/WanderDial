// The extension's audio document shares local storage with its popup, even when
// no window is open. Keep the storage and validation code independent of the UI.
const storagePrefix = document.documentElement.hasAttribute('data-pwa') ? 'wanderdial:' : ''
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
const stationId = s => s.code ? s.code + ':' + s.name : s.sources[0][0]
function compact({name, code, area, genre, sources}) {
  return {name, code, area, genre, sources: typeof sources === 'string' ? JSON.parse(sources) : sources}
}

// localStorage has no multi-key transactions. Roll back our own completed writes
// on quota errors and leave changes made by other windows alone.
function saveLibrary(changes) {
  const written = []
  try {
    for (const [key,value] of Object.entries(changes)) {
      const name = storagePrefix + key
      const before = localStorage.getItem(name)
      const after = JSON.stringify(value)
      if (before === after) continue
      localStorage.setItem(name,after)
      written.push({name,before,after})
    }
    return true
  } catch {
    for (const {name,before,after} of written.reverse()) {
      try {
        if (localStorage.getItem(name) !== after) continue
        if (before === null) localStorage.removeItem(name)
        else localStorage.setItem(name,before)
      } catch { /* Storage access itself may have been revoked. */ }
    }
    return false
  }
}
function streamIndex(station,url) {
  return url ? Math.max(0,station.sources.findIndex(route => route[0] === url)) : 0
}
function rememberListen(station,line,resolve = s => s) {
  const last = compact(resolve(station))
  const latest = {...last,lastLine:streamIndex(last,station.sources[line][0])}
  const key = stationId(last)
  const others = read('recent',[]).filter(item => stationId(resolve(item)) !== key)
  return saveLibrary({recent:[latest,...others.slice(0,99)],last})
}
