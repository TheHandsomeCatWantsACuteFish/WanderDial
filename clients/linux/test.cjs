const {test} = require('node:test')
const assert = require('node:assert/strict')
const {Readable} = require('node:stream')
const {relay,validate} = require('./bridge.cjs')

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
