// Simulate OS callbacks and a suspended JS clock, without a network connection or sound.
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {runInNewContext} from 'node:vm'

function fixture({limited=false}={}) {
  let now=1000, audio
  const keys={}, events={}, timers=new Set()
  const listen=(key,handler)=>{events[key]=handler}
  function advance(ms) {
    const end=now+ms
    for (;;) {
      const task=[...timers].sort((a,b)=>a.time-b.time)[0]
      if (!task || task.time>end) break
      timers.delete(task)
      now=Math.max(task.time,now)
      task.fn()
    }
    now=end
  }
  class Audio {
    currentTime=0
    readyState=4
    paused=true
    plays=0
    seekable={length:1,start:()=>35,end:()=>80}
    canPlayType() { return 'maybe' }
    play() { this.paused=false; this.plays++; return Promise.resolve() }
    pause() { this.paused=true; this.onpause?.() }
    removeAttribute() { this.src='' }
    load() { this.currentTime=0 }
  }
  const document={body:{append(a){audio=a}},hidden:false,addEventListener:listen,
    documentElement:{hasAttribute:key=>key==='data-pwa'}}
  const window={document,addEventListener:listen,dispatchEvent(){}}
  const mediaSession={setActionHandler(key,handler){
    if (limited && key==='stop') throw new Error('Unsupported')
    keys[key]=handler
  }}
  const audioSession={state:'active',type:'auto',addEventListener:listen}
  runInNewContext(readFileSync(new URL('ui/player.js',import.meta.url),'utf8'),{
    Audio, window,document, navigator:{mediaSession,audioSession:limited?undefined:audioSession},
    CustomEvent:class {},MediaMetadata:limited?undefined:class {constructor(info){Object.assign(this,info)}},
    URL,location:{href:'https://example.org/play/'},Hls:{DefaultConfig:{loader:class {}}},
    Date:{now:()=>now},performance:{now:()=>now},
    setTimeout(fn,ms){const task={time:now+ms,fn};timers.add(task);return task},
    clearTimeout(t){timers.delete(t)}
  })
  const cmd=window.radioCommand
  const state=()=>cmd({type:'state'})
  const play=()=>cmd({type:'play',volume:.7,station:{name:'Test',sources:[
    ['https://example.org/a.m3u8','HLS',128],['https://example.org/b','MP3',128]]}})
  const sleep=()=>cmd({type:'sleep',minutes:1}).until
  const visibility=hidden=>{document.hidden=hidden;events.visibilitychange()}
  const freeze=ms=>{now+=ms}
  return {keys,mediaSession,audioSession,events,audio,advance,freeze,state,play,sleep,cmd,visibility}
}
{
  const {keys,audio,mediaSession,audioSession,advance,state,play,visibility,sleep,freeze,events}=fixture()
  assert.equal(audioSession.type,'auto')
  play(); audio.onplaying()
  assert.equal(audioSession.type,'playback')
  assert.equal(mediaSession.metadata.title,'Test')
  assert.equal(mediaSession.playbackState,'playing')
  const deadline=sleep(), url=audio.src
  visibility(true)
  audio.onwaiting()
  assert.equal(mediaSession.playbackState,'playing')
  audio.onplaying()
  freeze(9000); audio.currentTime+=9; advance(0)
  assert.equal(state().line,0)
  keys.pause()
  assert.equal(state().status,'paused')
  assert.equal(mediaSession.playbackState,'paused')
  advance(11000)
  assert.equal(state().until,deadline)
  assert.equal(audio.src,url)
  visibility(false); events.pageshow()
  assert.equal(audio.plays,1)
  keys.play(); keys.play()
  assert.equal(audio.plays,2)
  assert.equal(audio.currentTime,77)
  audio.onplaying()
  assert.equal(state().status,'live')
  assert.equal(state().until,deadline)
  keys.stop(); visibility(false); keys.play()
  assert.equal(audio.plays,2)
  assert.equal(state().status,'idle')
  assert.equal(audioSession.type,'auto')
}
{
  const {audio,audioSession,events,state,advance,play,visibility,cmd}=fixture()
  play(); audio.onplaying()
  audioSession.state='interrupted'; events.statechange()
  audio.pause(); advance(25000)
  assert.equal(state().status,'paused')
  assert.equal(state().line,0)
  audioSession.state='active'; events.statechange()
  assert.equal(audio.plays,1) // No forced autoplay after a call.
  audio.paused=false; audio.onplaying()
  assert.equal(state().status,'live')
  visibility(true); audio.currentTime=8; advance(5000)
  assert.equal(state().line,0)
  advance(5000)
  assert.equal(state().line,1) // Still detect a real stall after recovery.
  audio.onplaying(); audio.pause()
  visibility(false); advance(5000)
  assert.equal(state().status,'paused')
  cmd({type:'resume'}); audio.onplaying()
  assert.equal(state().line,1)
}
for (const event of ['timeupdate','pageshow','wake','retry','play']) {
  const {audio,events,keys,state,play,visibility,sleep,freeze}=fixture()
  play(); audio.onplaying(); sleep(); visibility(true)
  if (event==='play') keys.pause()
  freeze(61000)
  const count=audio.plays
  if (event==='timeupdate') audio.ontimeupdate()
  if (event==='pageshow') events.pageshow()
  if (event==='wake') visibility(false)
  if (event==='retry') audio.onerror()
  if (event==='play') keys.play()
  assert.equal(state().status,'idle',event)
  assert.equal(audio.plays,count)
  assert.equal(state().until,0)
}
{
  const {keys,state,play,audio,advance}=fixture({limited:true})
  play(); keys.pause(); advance(10000)
  assert.equal(state().status,'paused')
  keys.play(); audio.onplaying()
  assert.equal(state().status,'live')
}
console.log('Simulated media controls, interruptions, suspended timers, lock/unlock and sleep expiry passed')
