// Build the website's self-contained /play/ subtree after website/build.py.
import {readFileSync as read, writeFileSync as write, mkdirSync, existsSync, copyFileSync} from 'node:fs'
import {fileURLToPath} from 'node:url'
import {createHash} from 'node:crypto'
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
asset('stations.pack',pack)
for (const file of ['app.js','catalog.js','player.js','language.js','style.css']) asset(file,read('ui/'+file))
for (const file of ['web.css','web.js','app.webmanifest','airwaves.svg']) asset(file,read('pwa/'+file))
for (const [lib,paths] of Object.entries({
  'hls.js':['dist/hls.min.js'], 'js-sha256':['build/sha256.min.js'],
  'sql.js':['dist/sql-wasm.js','dist/sql-wasm.wasm']
})) {
  const path = 'node_modules/'+lib+'/'
  for (const file of paths) asset(file.split('/').pop(),read(path+file))
  copyFileSync(path+(existsSync(path+'LICENSE')?'LICENSE':'LICENSE.txt'),out+lib+'-LICENSE.txt')
}
const logo = text('logo.svg').replace('rx="27"','')
for (const size of [48,128,180,192,512]) {
  asset(size+'.png',new Resvg(logo,{fitTo:{mode:'width',value:size}}).render().asPng())
}
const html = text('ui/index.html')
  .replace('<html ', '<html data-pwa ')
  .replace('initial-scale=1','initial-scale=1,viewport-fit=cover,interactive-widget=resizes-content')
  .replace('<!--web-head-->',text('pwa/head.html'))
  .replace('<!--web-tools-->',text('pwa/tools.html'))
  .replace('<!--web-settings-->',text('pwa/settings.html'))
  .replace('<!--audio-->','<script src="hls.min.js"></script><script src="player.js"></script>')
  .replace('<!--web-scripts-->','<script src="web.js"></script>')
asset('index.html',html)
// A complete shell is upgraded together. No change to streaming or catalog requests.
const worker = text('pwa/sw.js')
const version = createHash('sha256').update(worker)
for (const path of files) version.update(path).update(read(out+path))
write(out+'sw.js',worker.replace('__ASSETS__',JSON.stringify(files))
  .replace('__VERSION__',version.digest('hex').slice(0,20)))
console.log('Built WanderDial Web with '+files.length+' offline resources')
