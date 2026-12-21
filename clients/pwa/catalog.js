// Only included in the web build. webBundle contains a small, ordered subset of the
// same data and the digest of the complete HTTPS catalog generated at build time.
const webScripts = new Map()
function webScript(name) {
  if (!webScripts.has(name)) webScripts.set(name,new Promise((resolve,reject) => {
    const script = document.createElement('script')
    script.onload = resolve
    script.onerror = () => {
      webScripts.delete(name)
      script.remove()
      reject(Error(tr('下载失败')))
    }
    script.src = name
    document.head.append(script)
  }))
  return webScripts.get(name)
}

async function loadWebBundle() {
  // Keep one verified copy independent of the service worker's shell version.
  // The worker never downloads this file, including on the first Safari visit.
  const {digest,length,count} = webBundle
  const valid = bytes => bytes instanceof Uint8Array && bytes.length === length && sha256(bytes) === digest
  let bytes
  try { bytes = await cache(undefined,'web') } catch { /* Private browsing. */ }
  const cached = valid(bytes)
  if (!cached) {
    const resp = await fetch('web-'+digest+'.pack',{
      signal:AbortSignal.timeout(60000),cache:catalog.retry ? 'reload' : 'default'
    })
    if (!resp.ok) throw Error(tr('下载失败'))
    bytes = await limited(resp.body,length)
    if (!valid(bytes)) throw Error(tr('目录校验失败'))
  }
  const stream = new Blob([bytes]).stream().pipeThrough(new DecompressionStream('gzip'))
  const {rows,aliases} = JSON.parse(new TextDecoder().decode(await limited(stream,128*1024*1024)))
  if (rows.length !== count) throw Error(tr('电台数量不符'))
  const data = emptyCatalog(webBundle.original,false)
  for (let i=0; i<rows.length; i++) {
    addCatalogRow(data,rows[i])
    // Let search, play and pause events through while building the index.
    if (i%1500 === 1499 && !document.hidden) await new Promise(resolve => setTimeout(resolve,0))
  }
  for (const [a,b,c,d] of aliases) {
    const dest = data.lookup.get(c+':'+d)
    if (dest && !data.lookup.has(a+':'+b)) data.lookup.set(a+':'+b,dest)
  }
  if (!cached) {
    try { await cache(bytes,'web') } catch (error) { console.warn(error) }
  }
  return data
}
