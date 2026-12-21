const { isIP, BlockList } = require('node:net')
const { lookup } = require('node:dns').promises
const http = require('node:http')
const https = require('node:https')

const blocked = new BlockList()
for (const [ip,bits] of [['0.0.0.0',8],['10.0.0.0',8],['100.64.0.0',10],['127.0.0.0',8],
  ['169.254.0.0',16],['172.16.0.0',12],['192.168.0.0',16],['224.0.0.0',3],
  ['::',128],['::1',128],['fc00::',7],['fe80::',10],['ff00::',8]]) {
  blocked.addSubnet(ip,bits,isIP(ip) === 6 ? 'ipv6' : 'ipv4')
}
function validate(url) {
  const host = url.hostname.replace(/^\[|\]$/g,'')
  if (!['http:', 'https:'].includes(url.protocol) || url.username || url.password ||
      host === 'localhost' || host.endsWith('.localhost') ||
      (isIP(host) && blocked.check(host, isIP(host) === 6 ? 'ipv6' : 'ipv4')))
    throw Error('Invalid relay target')
}
// Resolve at connection time. Check redirect destinations just like the initial URL.
function publicLookup(host, options, callback) {
  lookup(host,{all:true, family:options.family || 0}).then(records => {
    const targets = records.filter(({address,family}) => !blocked.check(address, family === 6 ? 'ipv6' : 'ipv4'))
    if (!targets.length) return callback(Error('Invalid address'))
    if (options.all) callback(null,targets)
    else callback(null,targets[0].address,targets[0].family)
  },callback)
}
function get(url, options) {
  return new Promise((resolve,reject) => {
    const transport = url.protocol === 'https:' ? https : http
    transport.get(url, {...options,lookup:publicLookup},resolve).on('error',reject)
  })
}
// Let Chromium consume HLS fragments and catalog files as they arrive. Pulling one
// chunk at a time also stops the upstream socket when a listener changes station.
function boundedBody(response) {
  const limit = 24 * 1024 * 1024
  if (Number(response.headers['content-length']) > limit) {
    response.destroy()
    throw Error('Relay size limit exceeded')
  }
  const reader = response[Symbol.asyncIterator]()
  let size = 0
  return new ReadableStream({
    async pull(controller) {
      const {value,done} = await reader.next()
      if (done) return controller.close()
      size += value.byteLength
      if (size > limit) {
        response.destroy()
        throw Error('Relay size limit exceeded')
      }
      controller.enqueue(value)
    },
    cancel() { response.destroy() }
  })
}
async function relay(target, request, send = get) {
  let url = new URL(target)
  const headers = {'user-agent':'WanderDial/0.1 (Linux; Internet Radio)', 'accept-encoding':'identity'}
  const range = request.headers.get('range')
  if (range && /^bytes=\d+-\d*$/.test(range)) headers.range = range
  const signal = AbortSignal.any([request.signal, AbortSignal.timeout(60000)])
  for (let i = 0; i <= 6; ++i) {
    validate(url)
    const response = await send(url,{headers,signal})
    const status = response.statusCode
    if ([301,302,303,307,308].includes(status)) {
      response.destroy()
      if (!response.headers.location) throw Error('Missing redirect target')
      url = new URL(response.headers.location, url)
      continue
    }
    if (status !== 200 && status !== 206) {
      response.destroy()
      return new Response(null,{status:502})
    }
    const out = {'Content-Type':'application/octet-stream','X-Content-Type-Options':'nosniff',
      'Cache-Control':'no-store','X-Final-Url':url.href}
    if (status === 206 && response.headers['content-range']) out['Content-Range'] = response.headers['content-range']
    return new Response(boundedBody(response),{status,headers:out})
  }
  throw Error('Too many redirects')
}
module.exports = { relay, validate }
