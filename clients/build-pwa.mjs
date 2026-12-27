// Build the website's self-contained /play/ subtree after website/build.py.
import {readFileSync as read, writeFileSync as write, mkdirSync, existsSync, copyFileSync} from 'node:fs'
import {fileURLToPath} from 'node:url'
import {createHash} from 'node:crypto'
import {gunzipSync,gzipSync} from 'node:zlib'
import initSqlJs from 'sql.js'
import {Resvg} from '@resvg/resvg-js'

process.chdir(fileURLToPath(new URL('.',import.meta.url)))
const out = '../build/site/play/'
mkdirSync(out,{recursive:true})
const files = []
function asset(name,bytes) {
  write(out+name,bytes)
  files.push(name)
}
const text = path => read(path,'utf8')
const pack = read('../app/src/main/assets/stations.pack')
if (!text('ui/catalog.js').includes(createHash('sha256').update(pack).digest('hex')))
  throw Error('Update catalog.js to match the station pack')
// Keep the original file available for older pages and catalog updates. Only the
// web-specific projection is needed for a new install. Neither is precached by the worker.
write(out+'stations.pack',pack)
const SQL = await initSqlJs()
const db = new SQL.Database(gunzipSync(pack))
const rows = []
let stations = 0, streams = 0
db.each('SELECT name, code, area, genre, keywords, sources FROM stations ORDER BY rowid', row => {
  const routes = JSON.parse(row.sources)
  stations++
  streams += routes.length
  const secure = routes.filter(([url]) => /^https:\/\//i.test(url))
  if (secure.length) rows.push([row.name,row.code,row.area,row.genre,row.keywords,secure])
})
const aliases = db.exec("SELECT 'CN',old_name,'CN',current_name FROM cn_renames UNION ALL SELECT old_code,old_name,current_code,current_name FROM world_renames")[0]?.values || []
db.close()
const first = rows.findIndex(row => row[5].length > 1 && row[5].some(r => r[1] === 'MP3'))
if (rows.length < 30000 || first < 0) throw Error('Incomplete web station list')
if (first > 0) rows.unshift(rows.splice(first,1)[0])
const compressed = gzipSync(JSON.stringify({rows,aliases}),{level:9})
const digest = createHash('sha256').update(compressed).digest('hex')
const web = {digest, length:compressed.length, count:rows.length, starter:rows.slice(0,100),
  original:{stations,streams,bytes:pack.length}}
write(out+'web-'+digest+'.pack',compressed)
asset('style.css',read('ui/style.css'))
for (const file of ['web.css','app.webmanifest','airwaves.svg']) asset(file,read('pwa/'+file))
// The decoder must also be available when importing an offline file. HLS playback
// already needs a network connection, so leave the polyfill out of the app shell.
for (const file of ['sql-wasm.js','sql-wasm.wasm']) asset(file,read('node_modules/sql.js/dist/'+file))
write(out+'hls.min.js',read('node_modules/hls.js/dist/hls.min.js'))
for (const lib of ['hls.js','js-sha256','sql.js']) {
  const path = 'node_modules/'+lib+'/'
  copyFileSync(path+(existsSync(path+'LICENSE')?'LICENSE':'LICENSE.txt'),out+lib+'-LICENSE.txt')
}
const logo = text('logo.svg').replace('rx="27"','')
for (const size of [48,128,180,192,512]) {
  asset(size+'.png',new Resvg(logo,{fitTo:{mode:'width',value:size}}).render().asPng())
}
// One small, same-origin script is enough to select and play a station. Keep data
// external to HTML so names and URLs never become markup or inline script.
const radio = [text('ui/library.js'),text('ui/language.js'),text('node_modules/js-sha256/build/sha256.min.js'),
  text('ui/catalog.js'),'const webBundle = '+JSON.stringify(web),text('pwa/catalog.js'),
  text('ui/player.js'),text('ui/backup.js'),text('ui/app.js'),text('pwa/web.js')].join('\n;\n')
asset('radio.js',radio)
const html = text('ui/index.html')
  .replace('<html ', '<html data-pwa ')
  .replace('initial-scale=1','initial-scale=1,viewport-fit=cover,interactive-widget=resizes-content')
  .replace('<!--web-head-->',text('pwa/head.html'))
  .replace('<!--web-tools-->',text('pwa/tools.html'))
  .replace('<!--web-settings-->',text('pwa/settings.html'))
  .replace(/<script src="library\.js">[\s\S]*?<!--web-scripts-->/,'<script src="radio.js"></script>')
if (!html.includes('src="radio.js"')) throw Error('Missing web player script')
asset('index.html',html)
// Update the shell as a unit. The compact catalog is versioned by its own digest.
const worker = text('pwa/sw.js')
const version = createHash('sha256').update(worker)
for (const path of files) version.update(path).update(read(out+path))
write(out+'sw.js',worker.replace('__ASSETS__',JSON.stringify(files))
  .replace('__VERSION__',version.digest('hex').slice(0,20)))
console.log('Built WanderDial Web:',web.starter.length,'starter stations,',rows.length,
  'HTTPS stations,',compressed.length,'catalog bytes,',gzipSync(radio).length,'gzipped script bytes')
