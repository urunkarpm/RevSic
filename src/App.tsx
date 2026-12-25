import { useRef, useState } from 'react';
import { Activity, AudioWaveform, AudioLines, ChartNoAxesCombined, CircleHelp, CloudUpload, Disc3, FileAudio, Headphones, Layers3, Link2, Music2, Play, Radio, ScanSearch, Settings2, Sparkles, Upload, Waves, X } from 'lucide-react';

type Tab = 'overview' | 'stems' | 'rhythm' | 'arrangement' | 'sound-design';

const nav: { id: Tab; label: string; icon: typeof Activity }[] = [
  { id: 'overview', label: 'Overview', icon: ScanSearch },
  { id: 'stems', label: 'Stem separation', icon: Layers3 },
  { id: 'rhythm', label: 'Rhythm lab', icon: AudioWaveform },
  { id: 'arrangement', label: 'Arrangement', icon: ChartNoAxesCombined },
  { id: 'sound-design', label: 'Sound design', icon: Waves },
];

const tracks = [
  { name: 'Drums & percussion', detail: 'Kick · clap · hats · fills', color: 'mint', bars: [22,38,30,54,35,72,45,62,28,52,76,40,58,34,66,44,25,58,38,70,48,32,62,42] },
  { name: 'Bass', detail: 'Sub · mid-bass · groove', color: 'violet', bars: [12,18,16,28,20,44,25,38,18,30,48,24,38,20,42,28,14,36,22,46,30,18,40,24] },
  { name: 'Synths & leads', detail: 'Lead · chords · arps', color: 'blue', bars: [8,10,14,18,28,42,55,48,36,32,52,68,72,58,45,38,28,40,58,74,82,68,52,40] },
  { name: 'Atmosphere & FX', detail: 'Pads · risers · impacts', color: 'amber', bars: [4,6,8,12,18,24,32,42,52,62,48,36,28,34,46,58,70,78,64,52,44,38,30,20] },
];

function App() {
  const [tab, setTab] = useState<Tab>('overview');
  const [url, setUrl] = useState('');
  const [file, setFile] = useState<File | null>(null);
  const [dragging, setDragging] = useState(false);
  const [notice, setNotice] = useState('');
  const fileRef = useRef<HTMLInputElement>(null);

  const chooseFile = (picked?: File) => {
    if (!picked) return;
    if (!picked.type.startsWith('audio/')) { setNotice('Choose an audio file such as WAV, MP3, FLAC or M4A.'); return; }
    setFile(picked); setNotice('Audio loaded locally. Analysis engine is the next integration milestone.');
  };
  const submitUrl = () => {
    if (!/^https?:\/\//i.test(url.trim())) { setNotice('Paste a valid YouTube or audio URL first.'); return; }
    setNotice('Link saved. YouTube audio analysis needs an authorised audio source; RevSic will not rip protected streams.');
  };

  return <div className="app-shell">
    <aside className="sidebar">
      <a className="brand" href="#" aria-label="RevSic home"><span className="brand-mark"><AudioWaveform size={20}/></span><span>rev<span className="brand-accent">sic</span><sup>LAB</sup></span></a>
      <div className="workspace-label">WORKSPACE</div>
      <button className="workspace-switch"><span className="workspace-avatar">R</span><span><b>My studio</b><small>Personal workspace</small></span><Settings2 size={15}/></button>
      <div className="nav-label">ANALYSIS</div>
      <nav>{nav.map(item => { const Icon = item.icon; return <button key={item.id} className={tab === item.id ? 'nav-item active' : 'nav-item'} onClick={() => setTab(item.id)}><Icon size={17}/><span>{item.label}</span>{item.id === 'stems' && <span className="soon">BETA</span>}</button>; })}</nav>
      <div className="sidebar-bottom"><div className="pro-card"><div className="pro-icon"><Sparkles size={16}/></div><b>Make sound make sense.</b><p>Turn the tracks you love into production knowledge.</p><button onClick={() => setNotice('More learning tools are on the roadmap.')}>Explore the lab <span>↗</span></button></div><button className="help-link"><CircleHelp size={16}/> Help & feedback</button><div className="profile"><div className="profile-avatar">U</div><span><b>Personal studio</b><small>Free workspace</small></span><Settings2 size={16}/></div></div>
    </aside>

    <main className="main">
      <header className="topbar"><div className="breadcrumb">Workspace <span>/</span> <b>{nav.find(n => n.id === tab)?.label}</b></div><div className="top-actions"><span className="engine-status"><i/> ENGINE PREVIEW</span><button className="icon-button" aria-label="Settings"><Settings2 size={17}/></button><div className="top-avatar">U</div></div></header>
      <div className="content">
        <section className="page-heading"><div><div className="eyebrow"><span className="eyebrow-line"/> THE ELECTRONIC MUSIC LAB</div><h1>Understand the<br/><em>architecture</em> of sound.</h1><p className="intro">Drop in a track. Pull apart its layers. Discover the production decisions hiding inside the music.</p></div><div className="heading-art"><div className="orbit orbit-one"/><div className="orbit orbit-two"/><div className="orb-core"><AudioLines size={34}/></div><span className="orbit-dot dot-one"/><span className="orbit-dot dot-two"/><span className="orbit-dot dot-three"/></div></section>

        <section className="ingest-card" onDragOver={e => {e.preventDefault();setDragging(true);}} onDragLeave={() => setDragging(false)} onDrop={e => {e.preventDefault();setDragging(false);chooseFile(e.dataTransfer.files[0]);}} data-dragging={dragging}>
          <div className="ingest-top"><div className="ingest-icon"><CloudUpload size={21}/></div><div><h2>Start with a track</h2><p>Upload audio for analysis, or add a link to identify a track.</p></div><span className="format-pill">WAV · MP3 · FLAC · M4A</span></div>
          <div className="ingest-controls"><button className="upload-button" onClick={() => fileRef.current?.click()}><Upload size={16}/> Choose audio file</button><span className="or">or</span><div className="url-input"><Link2 size={16}/><input value={url} onChange={e => setUrl(e.target.value)} onKeyDown={e => e.key === 'Enter' && submitUrl()} placeholder="Paste a YouTube or audio link"/><button onClick={submitUrl} aria-label="Add link"><span>Analyse link</span><span>↗</span></button></div></div>
          <input ref={fileRef} type="file" accept="audio/*,.flac,.wav,.mp3,.m4a" hidden onChange={e => chooseFile(e.target.files?.[0])}/>
          {file && <div className="file-loaded"><FileAudio size={15}/><span>{file.name}</span><small>{(file.size/1024/1024).toFixed(1)} MB</small><button onClick={() => {setFile(null);setNotice('');}} aria-label="Remove file"><X size={14}/></button></div>}
          {notice && <div className="notice" role="status">{notice}</div>}
          <div className="drop-hint"> <Disc3 size={13}/> Drop an audio file anywhere in this area</div>
        </section>

        <div className="section-head"><div><div className="eyebrow">YOUR WORKBENCH</div><h2>Inside the studio</h2></div><span className="preview-tag">INTERFACE PREVIEW</span></div>
        <section className="analysis-grid">
          <div className="analysis-main panel"><div className="panel-head"><div><span className="panel-kicker">TRACK ANALYSIS</span><h3>{file ? file.name : 'The anatomy of a track'}</h3></div><span className="live-dot"><i/> READY</span></div><div className="track-placeholder"><div className="cover-art"><div className="cover-ring"/><div className="cover-center"><Music2 size={25}/></div><span className="cover-caption">REVSIC / 001</span></div><div className="track-meta"><b>{file ? 'Local audio selected' : 'Your next favourite track'}</b><span>{file ? 'Ready for the analysis pipeline' : 'Your analysis will appear here'}</span><div className="meta-chips"><span><Activity size={12}/> BPM —</span><span><Radio size={12}/> KEY —</span><span><Headphones size={12}/> GENRE —</span></div></div></div><div className="waveform-label"><span>WAVEFORM OVERVIEW</span><span>Awaiting audio analysis</span></div><div className="waveform">{Array.from({length:104},(_,i) => <i key={i} style={{height:`${12 + Math.abs(Math.sin(i*.31)*Math.cos(i*.083))*72 + (i%9===0?12:0)}%`}}/>)}</div><div className="timeline"><span>00:00</span><span>01:00</span><span>02:00</span><span>03:00</span><span>04:00</span></div></div>
          <div className="side-stack"><div className="panel insight-panel"><div className="mini-icon"><Sparkles size={17}/></div><span className="panel-kicker">THE BIG IDEA</span><h3>Listen beyond<br/>the surface.</h3><p>RevSic is being built to reveal the rhythm, layers, structure and sound design that make a track work.</p><div className="insight-foot"><span>FROM AUDIO TO UNDERSTANDING</span><AudioWaveform size={16}/></div></div><div className="panel pipeline-panel"><div className="panel-kicker">ANALYSIS PIPELINE</div>{[['01','Detect','Tempo, key & structure'],['02','Separate','Drums, bass, vocals & more'],['03','Reconstruct','Patterns, MIDI & sound design']].map(([n,t,d])=><div className="pipeline-row" key={n}><span>{n}</span><div><b>{t}</b><small>{d}</small></div><span className="pipeline-state">PLANNED</span></div>)}</div></div>
        </section>

        <section className="layers-section"><div className="layers-title"><div><div className="eyebrow">A CLOSER LISTEN</div><h2>Every layer has a story.</h2></div><span className="preview-tag">ILLUSTRATIVE VIEW</span></div><div className="layer-panel panel">{tracks.map(track=><div className="layer-row" key={track.name}><div className="layer-name"><span className={`layer-dot ${track.color}`}/><div><b>{track.name}</b><small>{track.detail}</small></div></div><div className={`layer-bars ${track.color}`}>{track.bars.map((height,i)=><i key={i} style={{height:`${height}%`}}/>)}</div><button className="layer-play" aria-label={`Preview ${track.name}`} onClick={() => setNotice('Isolated stem playback will be available after the separation engine is connected.')}><Play size={13} fill="currentColor"/></button></div>)}</div></section>
        <footer><span><span className="footer-mark">◉</span> REVSIC <span className="footer-muted">— MAKE THE MUSIC MAKE SENSE.</span></span><span>BUILT FOR THE CURIOUS.</span></footer>
      </div>
    </main>
  </div>;
}

export default App;