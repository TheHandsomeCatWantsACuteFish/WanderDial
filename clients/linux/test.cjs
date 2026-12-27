const {test} = require('node:test')
const assert = require('node:assert/strict')
const {Readable,PassThrough} = require('node:stream')
const {relay,validate} = require('./bridge.cjs')
const saveBackup = require('./backup.cjs')

test('the packaged player can save local JSON backups only', () => {
  const ui = {getURL:()=> 'wanderdial://app/index.html'}
  function offer(changes={},source=ui) {
    let result
    const item = {
      getURL:()=> 'blob:wanderdial://app/sample',getMimeType:()=> 'application/json',
      getFilename:()=> 'WanderDial-backup.json',getTotalBytes:()=> 1234,
      setSaveDialogOptions:options=>{result = options.filters[0].extensions},
      ...changes
    }
    saveBackup({preventDefault(){result=false}},item,source,ui)
    return result
  }
  assert.deepEqual(offer(),['json'])
  assert.equal(offer({},{...ui}),false)
  assert.equal(offer({getURL:()=> 'https://example.org/a.json'}),false)
  assert.equal(offer({getURL:()=> 'blob:wanderdial://app.example.org/sample'}),false)
  assert.equal(offer({getMimeType:()=> 'application/octet-stream'}),false)
  assert.equal(offer({getFilename:()=> 'radio.exe'}),false)
  assert.equal(offer({getTotalBytes:()=> 4194305}),false)
})

test('only public HTTP(S) targets without credentials', () => {
  for (const target of ['file:///etc/passwd','http://me:pw@example.com','http://0x7f000001',
      'http://[::ffff:127.0.0.1]','https://[::1]/','http://169.254.1.2','http://10.0.0.2']) {
    assert.throws(() => validate(new URL(target)),/Invalid relay/)
  }
})
test('redirects are checked and capped',async () => {
  for (const location of ['http://127.0.0.1/','/loop']) {
    let tries = 0
    await assert.rejects(relay('https://radio.invalid/',new Request('https://example.org/'),() => {
      tries++
      return {statusCode:302,headers:{location},destroy(){}}
    }),/Invalid relay|Too many redirects/)
    assert.equal(tries,location.startsWith('/') ? 7 : 1)
  }
})
test('HLS byte range and final playlist URL survive a redirect without cookies',async () => {
  const request = new Request('https://example.org/',{headers:{Range:'bytes=10-11',Cookie:'secret'}})
  const res = await relay('https://radio.invalid/live',request,(url,{headers}) => {
    assert.equal(headers.range,'bytes=10-11')
    assert.equal(headers.cookie,undefined)
    if (url.pathname === '/live') return {statusCode:307,headers:{location:'/new/list'},destroy(){}}
    return Object.assign(Readable.from([Buffer.from('ok')]),{statusCode:206,headers:{'content-range':'bytes 10-11/15'}})
  })
  assert.equal(res.status,206)
  assert.equal(res.headers.get('x-final-url'),'https://radio.invalid/new/list')
  assert.equal(res.headers.get('content-range'),'bytes 10-11/15')
  assert.equal(await res.text(),'ok')
})

const from = (source,headers={}) => relay('https://radio.invalid/stream',new Request('https://example.org/'),
  () => Object.assign(source,{statusCode:200,headers}))

test('a slow fragment is readable before EOF and cancelling it closes the upstream', {timeout:2000},async () => {
  const source = new PassThrough()
  const reader = (await from(source)).body.getReader()
  source.write('first')
  assert.equal(new TextDecoder().decode((await reader.read()).value),'first')
  assert.equal(source.readableEnded,false)
  await reader.cancel()
  assert.equal(source.destroyed,true)
})

test('relay enforces size limit with and without a declared length',async () => {
  const declared = new PassThrough()
  await assert.rejects(from(declared,{'content-length':String(24*1024*1024+1)}),/size limit/)
  assert.equal(declared.destroyed,true)
  const chunk = Buffer.alloc(1024*1024)
  const source = Readable.from(Array(25).fill(chunk))
  const reader = (await from(source)).body.getReader()
  for (let i=0;i<24;i++) assert.equal((await reader.read()).value.length,chunk.length)
  await assert.rejects(reader.read(),/size limit/)
  assert.equal(source.destroyed,true)
})

test('a broken upstream stream is not treated as a complete response',async () => {
  const source = new PassThrough()
  const response = await from(source)
  const body = response.arrayBuffer()
  source.write('partial')
  source.destroy(Error('interrupted'))
  await assert.rejects(body,/interrupted/)
})
