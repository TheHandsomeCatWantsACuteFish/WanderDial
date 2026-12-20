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
  // The iOS keyboard can shrink the visual viewport without changing 100dvh.
  // Keep results and the form inside the visible area without interfering with pinch zoom.
  const viewport = window.visualViewport
  const search = $('search')
  search.enterKeyHint = 'search'
  const done = node('button','',tr('完成'))
  done.id = 'doneSearch'
  done.type = 'button'
  document.querySelector('header').append(done)
  let frame, beforeKeyboard = 0
  function fitKeyboard() {
    const field = document.activeElement
    const editing = field === search || field === $('customName') || field === $('url')
    if (!editing) beforeKeyboard = 0
    const visible = viewport?.height || innerHeight
    const keyboard = editing && (!viewport || viewport.scale <= 1.05)
      && Math.max(beforeKeyboard,innerHeight) - visible > 95
    const root = document.body
    root.classList.toggle('typing',keyboard)
    root.classList.toggle('finding',keyboard && field === search)
    if (keyboard) {
      root.style.setProperty('--visible-height',Math.floor(visible)+'px')
      root.style.setProperty('--visible-top',Math.round(viewport?.offsetTop || 0)+'px')
    } else {
      root.style.removeProperty('--visible-height')
      root.style.removeProperty('--visible-top')
    }
  }
  function scheduleFit() {
    cancelAnimationFrame(frame)
    frame = requestAnimationFrame(fitKeyboard)
  }
  document.addEventListener('focusin',() => {
    if (!beforeKeyboard) beforeKeyboard = innerHeight
    scheduleFit()
  })
  document.addEventListener('focusout',scheduleFit)
  window.addEventListener('resize',scheduleFit)
  viewport?.addEventListener('resize',scheduleFit)
  viewport?.addEventListener('scroll',scheduleFit)
  function finishSearch() { search.blur(); fitKeyboard() }
  done.onclick = finishSearch
  search.addEventListener('keydown',event => {
    if (event.key === 'Enter' && !event.isComposing) finishSearch()
  })
  list.addEventListener('click',() => { if (document.activeElement === search) finishSearch() })
  new MutationObserver(() => { done.textContent = tr('完成') })
    .observe(document.documentElement,{attributes:true,attributeFilter:['lang']})
  if (navigator.mediaSession) {
    for (const [action,id] of [['previoustrack','prev'],['nexttrack','next']]) {
      try { navigator.mediaSession.setActionHandler(action,() => $(id).click()) } catch { /* Optional action. */ }
    }
  }
})()
