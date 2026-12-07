import { useState, useRef, useCallback } from 'react'
import { Capacitor } from '@capacitor/core'
import { Browser } from '@capacitor/browser'

const normalize = u => { u = u.trim(); if (!u) return null; if (!/^https?:\/\//i.test(u)) u = 'https://' + u; try { const x = new URL(u); return x.hostname.includes('.') ? x.href : null } catch { return null } }
const buzz = n => { try { navigator.vibrate?.(n) } catch { /* no haptics */ } }

function Panel({ id, label, hidden, value, setValue, onOpen, wipe }) {
  const [reveal, setReveal] = useState(false)
  const [bad, setBad] = useState(false)
  const ok = !!normalize(value)
  const btn = useRef(null)
  const go = () => {
    if (!ok) { setBad(true); buzz([20, 40, 20]); setTimeout(() => setBad(false), 500); return }
    buzz(18)
    const r = btn.current.getBoundingClientRect()
    onOpen(hidden, r.left + r.width / 2, r.top + r.height / 2)
  }
  return (
    <section className={'panel ' + (hidden ? 'dark' : 'light')}>
      <div className="meta"><span className="num">{id}</span><span className="lab">{label}</span>
        <span className={'led' + (ok ? ' on' : '')} /></div>
      <div className={'field' + (bad ? ' bad' : '')}>
        {hidden && <>
          <div className={'layer dots' + (reveal ? ' off' : '')} aria-hidden="true">{'•'.repeat(Math.min(value.length, 40))}</div>
          <div className={'layer clear' + (reveal ? ' on' : '')} aria-hidden="true">{value}</div>
        </>}
        <input className={hidden ? 'ghost' : ''} value={value} onChange={e => setValue(e.target.value)} placeholder={hidden ? 'private link' : 'example.com'}
          inputMode="url" autoCapitalize="none" autoCorrect="off" spellCheck="false" autoComplete="off" name={'t' + id} data-lpignore="true"
          aria-label={label + ' URL'} onKeyDown={e => e.key === 'Enter' && go()} />
      </div>
      <div className="actions">
        {hidden && <button className={'eye' + (reveal ? ' on' : '')} onClick={() => { buzz(10); setReveal(!reveal) }} aria-label={reveal ? 'Mask link' : 'Reveal link'}>
          <span className="eyeico" />{reveal ? 'MASK' : 'REVEAL'}</button>}
        {!hidden && <button className="eye" onClick={async () => { try { setValue(await navigator.clipboard.readText()); buzz(10) } catch { /* blocked */ } }}>PASTE</button>}
        {value && <button className="eye" onClick={() => { buzz(10); setValue('') }}>CLEAR</button>}
        <button ref={btn} className={'open' + (ok ? ' ready' : '')} onClick={go}>OPEN<i>↗</i></button>
      </div>
    </section>
  )
}

export default function App() {
  const [a, setA] = useState('')
  const [b, setB] = useState('')
  const [wipe, setWipe] = useState(null)
  const [viewer, setViewer] = useState(null)

  const open = useCallback((hidden, x, y) => {
    const u = normalize(hidden ? b : a)
    setWipe({ x, y, hidden })
    setTimeout(async () => {
      if (Capacitor.isNativePlatform()) { try { await Browser.open({ url: u }) } finally { setTimeout(() => setWipe(null), 300) } }
      else { setViewer({ url: u, hidden }); setTimeout(() => setWipe(null), 100) }
    }, 380)
  }, [a, b])

  return (
    <div className="app">
      <header><b>TWOPORT</b><span>2 LINKS · 1 SEAM</span></header>
      <Panel id="01" label="VISIBLE" value={a} setValue={setA} onOpen={open} />
      <div className="seam"><span /><em>◐</em><span /></div>
      <Panel id="02" label="HIDDEN" hidden value={b} setValue={setB} onOpen={open} />
      {wipe && <div className={'wipe ' + (wipe.hidden ? 'wd' : 'wl')} style={{ '--x': wipe.x + 'px', '--y': wipe.y + 'px' }} />}
      {viewer && <Viewer v={viewer} onClose={() => setViewer(null)} />}
    </div>
  )
}

function Viewer({ v, onClose }) {
  const [load, setLoad] = useState(true)
  return (
    <div className="viewer">
      <div className="vbar"><button onClick={onClose} aria-label="Back">←</button>
        <div>{v.hidden ? '▣ HIDDEN PAGE' : v.url.replace(/^https?:\/\//, '')}</div>
        <a href={v.url} target="_blank" rel="noreferrer" aria-label="Open in new tab">↗</a></div>
      {load && <div className="bar" />}
      <iframe title="page" src={v.url} onLoad={() => setLoad(false)} referrerPolicy="no-referrer" />
      <p>Some sites block embedding. On Android the real browser opens.</p>
    </div>
  )
}
