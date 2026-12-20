// The shared player is already running. Installation and caching are optional enhancements.
(() => {
  const install = $('installApp')
  const instructions = document.querySelector('.web-install')
  const native = $('nativeInstall')
  const standalone = matchMedia('(display-mode: standalone)')
  let prompt
  function updateInstall() {
    install.hidden = instructions.hidden = standalone.matches || !!navigator.standalone
    native.hidden = !prompt
  }
  window.addEventListener('beforeinstallprompt', event => {
    event.preventDefault()
    prompt = event
    updateInstall()
  })
  standalone.addEventListener('change',updateInstall)
  window.addEventListener('appinstalled', () => {
    prompt = null
    install.hidden = instructions.hidden = true
    notice(tr('安装完成'))
  })
  async function ask() {
    const request = prompt
    prompt = null
    native.hidden = true
    if (request) {
      try { await request.prompt(); return } catch { /* Use browser-specific instructions. */ }
    }
    $('settings').click()
    instructions.open = true
    instructions.scrollIntoView({block:'nearest'})
  }
  native.onclick = install.onclick = ask
  $('panel').addEventListener('close',() => { instructions.open = false })
  updateInstall()
  const banner = node('div','offline-banner')
  banner.setAttribute('role','status')
  $('deck').before(banner)
  function connectivity() {
    banner.hidden = navigator.onLine
    banner.textContent = tr('当前离线，仍可浏览已缓存的电台。')
  }
  connectivity()
  new MutationObserver(connectivity).observe(document.documentElement,{attributes:true,attributeFilter:['lang']})
  window.addEventListener('online',() => { connectivity(); check(false) })
  window.addEventListener('offline',connectivity)
  if ('serviceWorker' in navigator) {
    navigator.serviceWorker.register('./sw.js',{scope:'./',updateViaCache:'none'}).catch(error => {
      console.warn('Offline cache unavailable',error)
    })
  }
  if (navigator.mediaSession) {
    for (const [action,id] of [['previoustrack','prev'],['nexttrack','next']]) {
      try { navigator.mediaSession.setActionHandler(action,() => $(id).click()) } catch { /* Optional action. */ }
    }
  }
})()
