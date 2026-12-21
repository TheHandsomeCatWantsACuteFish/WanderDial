(() => {
  const web = !!window.document?.documentElement?.hasAttribute('data-pwa')
  const desktop = !web && (!!window.chrome?.webview || location.protocol === 'wanderdial:')
  if (!desktop && !web && location.pathname !== '/audio.html') return
  const state = {status: 'idle', station: null, line: 0, until: 0, volume: 0.7}
  const STALL_MS = 5000
  let audio, hls, watch, stable, sleep, attempts = 0, generation = 0
  // Safari grants playback to a specific element. Keep it when changing sources.
  const shared = web ? new Audio() : null
  let resume, reconcile, explicitPause = false
  const session = web && navigator.audioSession
  if (web) {
    shared.preload = 'none'
    document.body.append(shared)
  }
  function playbackMode(enabled) {
    if (!session) return
    try { session.type = enabled ? 'playback' : 'auto' } catch { /* Optional in WebKit. */ }
  }
  function send(status) {
    const buffering = status === 'loading' && (state.status === 'live' || state.buffering)
    if (web) state.buffering = buffering
    state.status = status
    state.switching = status === 'loading' && attempts > 0
    if (desktop || web) window.dispatchEvent(new CustomEvent('tuned', {detail: {...state}}))
    else chrome.runtime.sendMessage({to: 'ui', state, attempts, stallMs: STALL_MS}).catch(() => {})
    if (navigator.mediaSession) {
      try {
        navigator.mediaSession.playbackState = status === 'live' || state.buffering ? 'playing' :
          web && (status === 'idle' || status === 'failed') ? 'none' : 'paused'
      } catch { /* System controls are optional. */ }
    }
  }
  function clearStream() {
    generation++
    resume = reconcile = null
    explicitPause = false
    clearTimeout(watch)
    clearTimeout(stable)
    if (!audio) return
    const old = audio
    audio = null
    if (web) old.onerror = old.onended = old.onplaying = old.ontimeupdate = old.onwaiting = old.onpause = null
    hls?.destroy()
    hls = null
    old.pause()
    old.removeAttribute('src')
    old.load()
  }
  function stop(status = 'idle') {
    clearStream()
    useReplacement()
    clearTimeout(sleep)
    state.until = 0
    if (web) playbackMode(false)
    state.failureId = status === 'failed' ? Date.now() : null
    send(status)
  }
  function useReplacement() {
    if (!state.replacement) return false
    state.station = state.replacement
    state.replacement = null
    state.line = attempts = 0
    return true
  }
  function setSleep(until) {
    clearTimeout(sleep)
    state.until = until
    if (until) sleep = setTimeout(() => stop(), Math.max(0, until - Date.now()))
  }
  // A suspended tab may deliver a media event before its expired sleep timeout.
  function expired() {
    if (!web || !state.until || Date.now() < state.until) return false
    stop()
    return true
  }
  // A system pause is reversible. Keep the player, sleep deadline and lock-screen session.
  function pauseWeb(explicit = false) {
    if (expired() || !['live','loading','paused'].includes(state.status)) return
    clearTimeout(watch)
    clearTimeout(stable)
    explicitPause ||= explicit
    if (state.status !== 'paused') send('paused')
    if (explicit) audio?.pause()
  }
  function resumeWeb() {
    if (expired() || !state.station || ['idle','live','loading'].includes(state.status)) return
    if (state.status === 'paused' && resume && !audio.error && !audio.ended) return resume()
    if (state.status === 'failed') state.line = 0
    state.failureId = null
    attempts = 0
    tune()
  }
  function nextStream(stalled) {
    clearStream()
    if (!useReplacement()) {
      if (++attempts >= Math.max(2, state.station.sources.length)) return stop('failed')
      state.line = (state.line + 1) % state.station.sources.length
    }
    if (stalled) return tune()
    send('loading')
    watch = setTimeout(tune, state.station.sources.length > 1 ? 150 : 400)
  }
  // Resolve relative HLS segments against the broadcaster, not the local desktop bridge.
  const DesktopLoader = desktop && class extends Hls.DefaultConfig.loader {
    load(ctx, config, callbacks) {
      const original = ctx.url
      ctx.url = relayUrl(original)
      super.load(ctx, config, {...callbacks, onSuccess(response, stats, context, xhr) {
        context.url = original
        response.url = xhr?.getResponseHeader('X-Final-Url') || original
        callbacks.onSuccess(response, stats, context, xhr)
      }})
    }
  }
  function tune() {
    if (expired()) return
    clearStream()
    const {station, line} = state
    const [url, format] = station.sources[line]
    const a = audio = shared || new Audio()
    const token = generation
    const current = () => token === generation && audio === a
    if (web) {
      playbackMode(true)
      a.muted = !state.volume
    }
    a.volume = state.volume
    send('loading')
    function fail(stalled = false) {
      if (!current() || expired() || state.status === 'paused') return
      if (web && session?.state === 'interrupted') return pauseWeb()
      nextStream(stalled)
    }
    // Track actual progress, not network events. A stalled stream may still
    // send manifest updates or repeated waiting/playing events.
    let progressAt = performance.now()
    let position = a.currentTime
    let started = false, playAttempt = 0, waitingForHls = false
    function progress() {
      if (!current() || expired() || state.status === 'paused' || !started || a.seeking || a.currentTime === position) return
      position = a.currentTime
      progressAt = performance.now()
    }
    function checkProgress() {
      if (!current() || expired() || state.status === 'paused') return
      if (web && (session?.state === 'interrupted' || (started && a.paused && !a.error && !a.ended)))
        return pauseWeb()
      progress()
      const remaining = STALL_MS - (performance.now() - progressAt)
      if (remaining <= 0) fail(true)
      else watch = setTimeout(checkProgress, remaining)
    }
    function start() {
      const attempt = ++playAttempt
      if (current()) a.play().catch(error => {
        if (!current() || attempt !== playAttempt || expired() || state.status === 'paused') return
        if (web && (session?.state === 'interrupted' || (error.name === 'AbortError' && a.paused))) return pauseWeb()
        if (web && error.name === 'NotAllowedError') return stop('blocked')
        fail()
      })
    }
    a.onplaying = () => {
      if (!current() || expired()) return
      if (web && explicitPause) return a.pause()
      if (web && (a.paused || session?.state === 'interrupted')) return pauseWeb()
      if (state.status === 'paused') resetWatch()
      started = true
      progress()
      send('live')
      // Re-enable the full fallback cycle only once playback has been stable.
      clearTimeout(stable)
      stable = setTimeout(() => { if (current()) attempts = 0 }, 30000)
    }
    function resetWatch() {
      clearTimeout(watch)
      progressAt = performance.now()
      position = a.currentTime
      watch = setTimeout(checkProgress, STALL_MS)
    }
    if (web) {
      a.onpause = () => {
        if (current() && !waitingForHls && a.paused && !a.ended && !a.error) pauseWeb()
      }
      resume = () => {
        if (waitingForHls) return tune()
        explicitPause = false
        // A paused live playlist can be minutes behind. Rejoin its current seekable window.
        try {
          const seek = a.seekable
          if (format === 'HLS' && seek.length && seek.end(seek.length-1) - a.currentTime > 12)
            a.currentTime = Math.max(seek.start(seek.length-1),seek.end(seek.length-1)-3)
        } catch { /* Window moved while the stream was paused. */ }
        resetWatch()
        send('loading')
        start()
      }
      reconcile = () => {
        if (!current() || expired()) return
        if (session?.state === 'interrupted') return pauseWeb()
        if (waitingForHls) return // No source attached while the HLS library loads.
        if (a.paused && !a.error && !a.ended) return pauseWeb()
        if (state.status === 'paused') {
          // Only follow a resume initiated by the OS. Never start audio on focus alone.
          if (explicitPause || a.paused || a.ended || a.error) return
          send('loading')
          if (a.readyState >= 3) a.onplaying()
        }
        // Allow a fresh progress sample after WebKit has suspended JavaScript timers.
        resetWatch()
      }
    }
    a.onerror = a.onended = () => fail()
    a.ontimeupdate = progress
    a.onwaiting = () => {
      if (!current() || expired() || state.status === 'paused') return
      progress()
      clearTimeout(stable)
      if (state.status !== 'loading') send('loading')
    }
    watch = setTimeout(checkProgress, STALL_MS)
    if (navigator.mediaSession) {
      try {
        navigator.mediaSession.metadata = new MediaMetadata({title: station.name, artist: 'WanderDial',
          artwork: (web ? [192,512] : [128]).map(size => ({
            src: location.protocol === 'wanderdial:' ? document.querySelector('link[rel=icon]').href :
              new URL(size+'.png',location.href).href,
            sizes: size+'x'+size,type:'image/png'}))})
      } catch { /* A missing metadata API should not disable transport controls. */ }
      const action = (key,handler) => {
        try { navigator.mediaSession.setActionHandler(key,handler) } catch { /* Unsupported action. */ }
      }
      action('pause', web ? () => pauseWeb(true) : () => stop())
      action('play', web ? resumeWeb : () => {
        if (state.status === 'failed') state.line = 0
        state.failureId = null
        attempts = 0
        tune()
      })
      if (web) action('stop',() => stop())
    }
    if (!/^https?:\/\//i.test(url)) return fail()
    const needsHls = format === 'HLS' && !(web && a.canPlayType('application/vnd.apple.mpegurl'))
    if (web && needsHls && typeof Hls === 'undefined') {
      // Safari uses native HLS. Other browsers only need this library for a playlist.
      waitingForHls = true
      webScript('hls.min.js').then(() => {
        if (!current() || state.status === 'paused' || expired()) return
        waitingForHls = false
        attach()
      }).catch(() => fail())
    } else attach()
    function attach() {
      if (!needsHls || !Hls.isSupported()) {
        a.src = url
        start()
        return
      }
      hls = new Hls({enableWorker: false, maxBufferLength: 20, backBufferLength: 0,
        ...(desktop ? {loader: DesktopLoader} : {})})
      hls.on(Hls.Events.ERROR, (_, e) => { if (e.fatal) fail() })
      if (!web) hls.on(Hls.Events.MANIFEST_PARSED, start)
      hls.attachMedia(a)
      hls.loadSource(url)
      if (web) start()
    }
  }
  function command(c) {
    switch (c.type) {
      case 'catalog': {
        const old = state.replacement || state.station
        if (!old?.code || c.code !== old.code || c.name !== old.name ||
            c.revision <= (state.revision || 0)) break
        const url = state.station.sources[state.line][0]
        const index = c.station.sources.findIndex(route => route[0] === url)
        state.revision = c.revision
        if (index < 0 && audio) {
          // Retire a removed URL only after playback stops or stalls.
          state.replacement = c.station
        } else {
          if (JSON.stringify(state.station.sources) !== JSON.stringify(c.station.sources)) attempts = 0
          state.replacement = null
          state.station = c.station
          state.line = Math.max(0,index)
        }
        send(state.status)
        break
      }
      case 'resumeTimeout':
        // The old extension audio document was reclaimed during this attempt.
        // Keep the original deadline and count this timeout exactly once.
        if (state.station || desktop) break
        Object.assign(state,c.state)
        attempts = c.attempts
        if (state.until && state.until <= Date.now()) stop()
        else {
          setSleep(state.until)
          nextStream(true)
        }
        break
      case 'play':
        state.revision = c.revision || 0
        state.replacement = null
        state.failureId = null
        state.station = c.station
        state.line = c.line || 0
        attempts = 0
        state.volume = c.volume
        tune()
        break
      case 'stop': stop(); break
      case 'resume': if (web) resumeWeb(); break
      case 'volume':
        state.volume = c.volume
        if (audio) {
          if (web) audio.muted = !c.volume
          audio.volume = c.volume
        }
        break
      case 'sleep':
        setSleep(c.minutes ? Date.now() + c.minutes * 60000 : 0)
        send(state.status)
        break
    }
    return {...state}
  }
  if (web) {
    function wake() {
      if (!expired()) reconcile?.()
    }
    session?.addEventListener?.('statechange', wake)
    document.addEventListener('visibilitychange', () => { if (!document.hidden) wake() })
    window.addEventListener('pageshow', wake)
  }
  if (desktop || web) window.radioCommand = command
  else chrome.runtime.onMessage.addListener((msg, sender, reply) => {
    if (sender.id === chrome.runtime.id && msg.to === 'player') reply(command(msg.command))
  })
})()
