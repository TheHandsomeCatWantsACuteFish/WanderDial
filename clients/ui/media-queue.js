// Only the offscreen extension player needs a second copy of a queue. Personal
// lists resolve against storage. Load the verified catalog only on a hardware
// skip in Discover, so opening the popup never starts two database decoders.
const queueScripts = new Map()
let catalogKey, catalogRows

function queueScript(name) {
  if (!queueScripts.has(name)) queueScripts.set(name,new Promise((resolve,reject) => {
    const script = document.createElement('script')
    script.onload = resolve
    script.onerror = () => {
      queueScripts.delete(name)
      reject(Error('Could not load the local player module'))
    }
    script.src = name
    document.head.append(script)
  }))
  return queueScripts.get(name)
}

async function filteredStations({region,area,genre,query}) {
  await Promise.all(['language.js','sql-wasm.js','sha256.min.js'].map(queueScript))
  await queueScript('catalog.js')
  const {stations} = await loadCatalog()
  const terms = searchTerms(query)
  // Release the search index after filtering. Keep sources encoded until tuning.
  return stations.filter(s => (!region || s.code === region) && (!area || s.area === area) &&
    (genre === '全部' || s.genre === genre) && (!terms.length || matchesSearch(s,terms)))
    .map(({name,code,area,genre,sources}) => ({name,code,area,genre,sources}))
}

async function backgroundStations(queue) {
  if (queue.view !== 'discover') {
    catalogRows = null
    const saved = new Map(read(queue.view,[]).map(s => [stationId(s),s]))
    return queue.keys.map(id => saved.get(id)).filter(Boolean)
  }
  const key = JSON.stringify(queue)
  if (!catalogRows || catalogKey !== key) {
    catalogKey = key
    const rows = catalogRows = filteredStations(queue)
    rows.catch(() => { if (catalogRows === rows) catalogRows = null })
  }
  return catalogRows
}
